package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.adapters.xml.SecureXml;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Lecture d'une réponse {@code 207 Multi-Status} à un {@code PROPFIND} (RFC 4918, 14.16) : une
 * {@link Resource} par élément {@code response}, avec les propriétés de ses {@code propstat} en
 * {@code 2xx}. Une réponse sans {@code propstat} réussi (un {@code status} 404, par exemple) est
 * ignorée.
 *
 * <p>Le document vient du réseau : il est lu par {@link SecureXml#parseWithoutDoctype} (aucun
 * {@code DOCTYPE}, aucune entité externe), et chaque texte est borné à {@value #MAX_TEXT} caractères.</p>
 */
final class MultiStatus {

    /** Longueur maximale d'un texte : un {@code href}, une date, une taille, un ETag. */
    static final int MAX_TEXT = 16_384;

    private static final String DAV = "DAV:";
    private static final Pattern STATUS = Pattern.compile("^HTTP/\\d(?:\\.\\d)?\\s+(\\d{3})(?:\\s.*)?$");

    private MultiStatus() {
    }

    /**
     * Ressource décrite par un {@code PROPFIND}.
     *
     * @param href         le {@code href} reçu
     * @param segments     ses segments décodés
     * @param collection   {@code true} pour une collection (un dossier)
     * @param size         la taille en octets, ou -1 si le serveur ne l'a pas donnée
     * @param lastModified la date de dernière modification, ou {@code null} si absente
     * @param etag         l'ETag, ou {@code null} si absent
     */
    record Resource(String href, List<String> segments, boolean collection, long size, Instant lastModified,
                    String etag) {

        /** Fige les segments. */
        Resource {
            segments = List.copyOf(segments);
        }

        /** @return l'ETag s'il est fort, seul utilisable dans {@code If-Match} ; {@code null} sinon */
        String strongEtag() {
            return etag == null || etag.startsWith("W/") ? null : etag;
        }
    }

    /**
     * @param body     le corps de la réponse
     * @param systemId l'URL interrogée, pour les messages
     * @return les ressources décrites, dans l'ordre du document
     * @throws IOException si le document est illisible ou décrit une ressource incohérente
     */
    static List<Resource> parse(InputStream body, String systemId) throws IOException {
        Handler handler = new Handler();
        try {
            SecureXml.parseWithoutDoctype(body, systemId, handler);
        } catch (SAXException e) {
            throw new IOException("Réponse PROPFIND illisible de " + systemId + " : " + e.getMessage(), e);
        }
        return handler.resources;
    }

    /**
     * @param line une ligne d'état, par exemple {@code HTTP/1.1 200 OK}
     * @return son code, ou -1 si la ligne est illisible
     */
    static int statusCode(String line) {
        Matcher matcher = STATUS.matcher(line.strip());
        return matcher.matches() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    /** Lecteur SAX : suit les éléments {@code DAV:} utiles, ignore les autres. */
    private static final class Handler extends DefaultHandler {

        private final List<Resource> resources = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private final List<String> open = new ArrayList<>();

        // réponse en cours
        private String href;
        private boolean responseOk;
        private boolean collection;
        private long size;
        private Instant lastModified;
        private String etag;

        // propstat en cours
        private boolean propCollection;
        private String propSize;
        private String propDate;
        private String propEtag;
        private int propStatus;

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) {
            String name = DAV.equals(uri) ? localName : "";
            open.add(name);
            text.setLength(0);
            switch (name) {
                case "response" -> {
                    href = null;
                    responseOk = false;
                    collection = false;
                    size = -1;
                    lastModified = null;
                    etag = null;
                }
                case "propstat" -> {
                    propCollection = false;
                    propSize = null;
                    propDate = null;
                    propEtag = null;
                    propStatus = -1;
                }
                case "collection" -> {
                    if (parent().equals("resourcetype")) {
                        propCollection = true;
                    }
                }
                default -> {
                    // élément sans effet à l'ouverture
                }
            }
        }

        @Override
        public void characters(char[] characters, int start, int length) throws SAXException {
            if (text.length() + length > MAX_TEXT) {
                throw new SAXException("texte de plus de " + MAX_TEXT + " caractères");
            }
            text.append(characters, start, length);
        }

        @Override
        public void endElement(String uri, String localName, String qName) throws SAXException {
            String parent = parent();
            String name = open.removeLast();
            String value = text.toString().strip();
            text.setLength(0);
            switch (name) {
                case "href" -> {
                    if (parent.equals("response")) {
                        href = value;
                    }
                }
                case "getcontentlength" -> propSize = value;
                case "getlastmodified" -> propDate = value;
                case "getetag" -> propEtag = value.isEmpty() ? null : value;
                case "status" -> {
                    if (parent.equals("propstat")) {
                        propStatus = statusCode(value);
                    }
                }
                case "propstat" -> endPropstat();
                case "response" -> endResponse();
                default -> {
                    // élément sans effet
                }
            }
        }

        /** Garde les propriétés d'un {@code propstat} réussi ; une propriété absente (404) est ignorée. */
        private void endPropstat() throws SAXException {
            if (propStatus < 200 || propStatus > 299) {
                return;
            }
            responseOk = true;
            collection |= propCollection;
            try {
                if (propSize != null) {
                    size = Long.parseLong(propSize);
                    if (size < 0) {
                        throw new NumberFormatException("taille négative");
                    }
                }
                if (propDate != null) {
                    lastModified = HttpDates.parse(propDate);
                }
            } catch (IllegalArgumentException e) {
                throw new SAXException("propriété illisible pour « " + RelativePath.printable(String.valueOf(href))
                        + " » : " + e.getMessage(), e);
            }
            if (propEtag != null) {
                etag = propEtag;
            }
        }

        private void endResponse() throws SAXException {
            if (href == null) {
                throw new SAXException("élément response sans href");
            }
            if (!responseOk) {
                return;   // ressource absente ou propriétés refusées
            }
            try {
                resources.add(new Resource(href, DavPaths.segments(href), collection, size, lastModified, etag));
            } catch (IllegalArgumentException e) {
                throw new SAXException(e.getMessage(), e);
            }
        }

        /** @return le nom local du parent de l'élément courant, vide hors de l'espace {@code DAV:} */
        private String parent() {
            return open.size() >= 2 ? open.get(open.size() - 2) : "";
        }
    }
}
