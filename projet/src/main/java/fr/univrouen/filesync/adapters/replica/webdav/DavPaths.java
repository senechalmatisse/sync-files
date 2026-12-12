package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Chemins dans les URL WebDAV, segment par segment : encodage des noms envoyés, décodage des
 * {@code href} reçus.
 *
 * <p>Encodage : chaque octet UTF-8 d'un nom est écrit {@code %XX}, sauf les caractères non
 * réservés de la RFC 3986 ({@code A-Z a-z 0-9 - . _ ~}) ; un nom ne peut donc jamais changer de
 * dossier ni porter une requête ou un fragment. Décodage : un {@code href} est une URL absolue ou un
 * chemin absolu (RFC 4918, 8.3) ; ses {@code %XX} et ses caractères bruts sont lus en UTF-8 strict,
 * un segment vide, {@code .}, {@code ..} ou qui contiendrait {@code /} une fois décodé est refusé.</p>
 */
final class DavPaths {

    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final Pattern ABSOLUTE_URL = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*://");

    private DavPaths() {
    }

    /**
     * @param segment un nom de fichier ou de dossier
     * @return le nom encodé pour une URL
     */
    static String encodeSegment(String segment) {
        StringBuilder encoded = new StringBuilder(segment.length() + 8);
        for (byte octet : segment.getBytes(StandardCharsets.UTF_8)) {
            int value = octet & 0xFF;
            if (unreserved(value)) {
                encoded.append((char) value);
            } else {
                encoded.append('%').append(HEX.toHexDigits(octet));
            }
        }
        return encoded.toString();
    }

    /**
     * @param href un {@code href} reçu : URL absolue ou chemin absolu
     * @return ses segments décodés, sans le {@code /} final d'une collection ; vide pour {@code /}
     * @throws IllegalArgumentException si le {@code href} n'est pas lisible ou porte un segment refusé
     */
    static List<String> segments(String href) {
        String path = pathOf(href.strip());
        String[] raw = path.substring(1).split("/", -1);
        List<String> segments = new ArrayList<>(raw.length);
        for (int i = 0; i < raw.length; i++) {
            if (raw[i].isEmpty()) {
                if (i == raw.length - 1) {
                    break;   // « / » final d'une collection
                }
                throw new IllegalArgumentException("segment vide dans « " + RelativePath.printable(href) + " »");
            }
            String name = decode(raw[i], href);
            if (name.equals(".") || name.equals("..") || name.indexOf('/') >= 0) {
                throw new IllegalArgumentException("segment refusé dans « " + RelativePath.printable(href) + " »");
            }
            segments.add(name);
        }
        return segments;
    }

    private static String pathOf(String href) {
        String path = href;
        if (ABSOLUTE_URL.matcher(href).find()) {
            int start = href.indexOf('/', href.indexOf("://") + 3);
            path = start < 0 ? "/" : href.substring(start);
        }
        int end = indexOfAny(path);
        path = end < 0 ? path : path.substring(0, end);
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("href ni absolu ni URL : « " + RelativePath.printable(href) + " »");
        }
        return path;
    }

    private static int indexOfAny(String text) {
        int a = text.indexOf('?');
        int b = text.indexOf('#');
        return a < 0 ? b : b < 0 ? a : Math.min(a, b);
    }

    private static String decode(String raw, String href) {
        ByteArrayOutputStream octets = new ByteArrayOutputStream(raw.length());
        for (int i = 0; i < raw.length(); ) {
            char c = raw.charAt(i);
            if (c == '%') {
                if (i + 2 >= raw.length()) {
                    throw new IllegalArgumentException("%XX tronqué dans « " + RelativePath.printable(href) + " »");
                }
                try {
                    octets.write(HexFormat.fromHexDigits(raw, i + 1, i + 3));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("%XX invalide dans « " + RelativePath.printable(href) + " »", e);
                }
                i += 3;
            } else {
                int codePoint = raw.codePointAt(i);
                octets.writeBytes(Character.toString(codePoint).getBytes(StandardCharsets.UTF_8));
                i += Character.charCount(codePoint);
            }
        }
        CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return utf8.decode(ByteBuffer.wrap(octets.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("nom qui n'est pas de l'UTF-8 dans « " + RelativePath.printable(href)
                    + " »", e);
        }
    }

    private static boolean unreserved(int c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                || c == '-' || c == '.' || c == '_' || c == '~';
    }
}
