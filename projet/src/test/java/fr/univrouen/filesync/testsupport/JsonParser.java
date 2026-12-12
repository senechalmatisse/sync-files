package fr.univrouen.filesync.testsupport;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lecteur JSON strict (RFC 8259) pour vérifier ce qu'écrivent les vues, sans bibliothèque : objets
 * en {@link Map} ordonnée, tableaux en {@link List}, chaînes, nombres en {@link BigDecimal},
 * booléens et {@code null}. Tout écart (caractère de contrôle brut dans une chaîne, échappement
 * inconnu, virgule finale, texte après la valeur) lève une {@link IllegalArgumentException}.
 */
public final class JsonParser {

    private final String text;
    private int position;

    private JsonParser(String text) {
        this.text = text;
    }

    /**
     * @param text un document JSON
     * @return sa valeur
     * @throws IllegalArgumentException si le document n'est pas du JSON valide
     */
    public static Object parse(String text) {
        JsonParser parser = new JsonParser(text);
        Object value = parser.value();
        parser.spaces();
        if (parser.position != text.length()) {
            throw parser.error("texte après la valeur");
        }
        return value;
    }

    /**
     * @param text un document JSON dont la valeur est un objet
     * @return cet objet
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(String text) {
        Object value = parse(text);
        if (!(value instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("objet JSON attendu : " + text);
        }
        return (Map<String, Object>) value;
    }

    private Object value() {
        spaces();
        if (position >= text.length()) {
            throw error("valeur attendue");
        }
        char c = text.charAt(position);
        return switch (c) {
            case '{' -> object();
            case '[' -> array();
            case '"' -> string();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> number();
        };
    }

    private Map<String, Object> object() {
        Map<String, Object> object = new LinkedHashMap<>();
        position++;
        spaces();
        if (peek('}')) {
            position++;
            return object;
        }
        while (true) {
            spaces();
            if (!peek('"')) {
                throw error("nom de champ attendu");
            }
            String name = string();
            spaces();
            expect(':');
            if (object.containsKey(name)) {
                throw error("champ en double : " + name);
            }
            object.put(name, value());
            spaces();
            if (peek(',')) {
                position++;
            } else {
                expect('}');
                return object;
            }
        }
    }

    private List<Object> array() {
        List<Object> array = new ArrayList<>();
        position++;
        spaces();
        if (peek(']')) {
            position++;
            return array;
        }
        while (true) {
            array.add(value());
            spaces();
            if (peek(',')) {
                position++;
            } else {
                expect(']');
                return array;
            }
        }
    }

    private String string() {
        expect('"');
        StringBuilder value = new StringBuilder();
        while (true) {
            if (position >= text.length()) {
                throw error("chaîne non terminée");
            }
            char c = text.charAt(position++);
            if (c == '"') {
                return value.toString();
            }
            if (c < 0x20) {
                throw error("caractère de contrôle brut dans une chaîne");
            }
            if (c != '\\') {
                value.append(c);
                continue;
            }
            if (position >= text.length()) {
                throw error("échappement non terminé");
            }
            char escape = text.charAt(position++);
            switch (escape) {
                case '"' -> value.append('"');
                case '\\' -> value.append('\\');
                case '/' -> value.append('/');
                case 'b' -> value.append('\b');
                case 'f' -> value.append('\f');
                case 'n' -> value.append('\n');
                case 'r' -> value.append('\r');
                case 't' -> value.append('\t');
                case 'u' -> {
                    if (position + 4 > text.length()
                            || !text.substring(position, position + 4).matches("[0-9a-fA-F]{4}")) {
                        throw error("échappement unicode invalide");
                    }
                    value.append((char) Integer.parseInt(text.substring(position, position + 4), 16));
                    position += 4;
                }
                default -> throw error("échappement inconnu : " + escape);
            }
        }
    }

    private Object literal(String word, Object value) {
        if (!text.startsWith(word, position)) {
            throw error(word + " attendu");
        }
        position += word.length();
        return value;
    }

    private BigDecimal number() {
        int start = position;
        while (position < text.length() && "+-0123456789.eE".indexOf(text.charAt(position)) >= 0) {
            position++;
        }
        String number = text.substring(start, position);
        if (number.isEmpty() || !number.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")) {
            throw error("nombre invalide : " + number);
        }
        return new BigDecimal(number);
    }

    private void spaces() {
        while (position < text.length() && " \t\n\r".indexOf(text.charAt(position)) >= 0) {
            position++;
        }
    }

    private boolean peek(char c) {
        return position < text.length() && text.charAt(position) == c;
    }

    private void expect(char c) {
        if (!peek(c)) {
            throw error("« " + c + " » attendu");
        }
        position++;
    }

    private IllegalArgumentException error(String problem) {
        return new IllegalArgumentException("JSON invalide à la position " + position + " : " + problem);
    }
}
