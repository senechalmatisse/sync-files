package fr.univrouen.filesync.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Le lecteur JSON des tests doit être strict : sinon, vérifier qu'une vue écrit du JSON valide ne
 * prouverait rien.
 */
@DisplayName("Lecteur JSON des tests")
class JsonParserTest {

    @Test
    @DisplayName("lit objets, tableaux, chaînes échappées, nombres, booléens et null")
    void readsValidDocuments() {
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("a", List.of(BigDecimal.ONE, new BigDecimal("-2.5e3"), true, false));
        expected.put("b", null);
        expected.put("c", "x\"y\\z/\té");

        assertEquals(expected, JsonParser.object(
                " {\"a\": [1, -2.5e3, true, false], \"b\": null,\n \"c\": \"x\\\"y\\\\z\\/\\t\\u00e9\"} "));
        assertEquals(List.of(), JsonParser.parse("[]"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"", "{", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "{a: 1}", "[1] [2]", "\"\t\"",
            "\"\\x\"", "\"\\u12\"", "\"\\u-001\"", "01", "1.", "+1", "tru", "{\"a\":1,\"a\":2}", "'texte'"})
    @DisplayName("refuse tout document invalide")
    void refusesInvalidDocuments(String document) {
        assertThrows(IllegalArgumentException.class, () -> JsonParser.parse(document));
    }
}
