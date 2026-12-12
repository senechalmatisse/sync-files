package fr.univrouen.filesync.adapters.view;

import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Écriture des valeurs JSON (RFC 8259) dont les vues ont besoin. Les chaînes sont échappées et la
 * sortie reste en ASCII : chaque caractère hors ASCII s'écrit sous sa forme échappée (barre oblique
 * inverse, lettre {@code u}, quatre chiffres hexadécimaux), si bien que le document se lit à
 * l'identique quel que soit l'encodage de la console.
 */
final class Json {

    private static final HexFormat HEX = HexFormat.of();

    private Json() {
    }

    /**
     * @param text une chaîne quelconque
     * @return la chaîne JSON correspondante, guillemets compris
     */
    static String string(String text) {
        StringBuilder json = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                default -> {
                    if (c < 0x20 || c > 0x7E) {
                        json.append("\\u").append(HEX.toHexDigits(c));
                    } else {
                        json.append(c);
                    }
                }
            }
        }
        return json.append('"').toString();
    }

    /**
     * @param texts des chaînes
     * @return le tableau JSON de ces chaînes, sur une ligne
     */
    static String strings(List<String> texts) {
        return texts.stream().map(Json::string).collect(Collectors.joining(", ", "[", "]"));
    }
}
