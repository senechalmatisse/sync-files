package fr.univrouen.filesync.adapters.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.testsupport.Console;
import fr.univrouen.filesync.testsupport.JsonParser;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * État d'un profil en JSON.
 */
@DisplayName("Vue JSON de l'état d'un profil")
class JsonStatusViewTest {

    private static final Instant DATE_A = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant DATE_B = Instant.parse("2026-12-01T10:00:00.123456789Z");
    private static final String BACKSLASH = "\\";

    private final Console console = new Console();
    private final JsonStatusView view = new JsonStatusView(console.stream());

    @Test
    @DisplayName("profil sans sync : tableaux vides et lastSync nul")
    void neverSynchronized() {
        view.render(Profile.builder().name("p").sideA(URI.create("file:///a/")).sideB(URI.create("file:///b/")).build());

        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("format", BigDecimal.ONE);
        expected.put("profile", "p");
        expected.put("sides", Map.of("A", "file:///a/", "B", "file:///b/"));
        expected.put("exclusions", List.of());
        expected.put("onConflict", "ask");
        expected.put("lastSync", null);
        expected.put("entries", List.of());
        assertEquals(expected, JsonParser.object(console.text()));
    }

    @Test
    @DisplayName("registre : dossiers et fichiers, une date par côté en ISO 8601")
    void registryEntries() {
        Registry registry = Registry.empty()
                .apply(new RegistryChange.Put(RegistryEntry.directory(RelativePath.of("docs"))))
                .apply(new RegistryChange.Put(RegistryEntry.file(RelativePath.of("docs/notes.txt"), DATE_A, DATE_B)))
                .withLastSync(DATE_A);
        view.render(Profile.builder().name("p").sideA(URI.create("file:///a/")).sideB(URI.create("file:///b/"))
                .exclude("*.tmp").conflictPolicy(ConflictPolicy.KEEP_BOTH).registry(registry).build());

        Map<String, Object> status = JsonParser.object(console.text());
        assertEquals(List.of("*.tmp"), status.get("exclusions"));
        assertEquals("keep-both", status.get("onConflict"));
        assertEquals("2026-12-01T10:00:00Z", status.get("lastSync"));
        assertEquals(List.of(
                Map.of("path", "docs", "type", "directory"),
                Map.of("path", "docs/notes.txt", "type", "file",
                        "dateA", "2026-12-01T10:00:00Z", "dateB", "2026-12-01T10:00:00.123456789Z")),
                status.get("entries"));
    }

    @Test
    @DisplayName("chaînes échappées, sortie en ASCII : guillemets, barres obliques inverses, accents, tabulations")
    void escapesEverything() {
        String pattern = "*\"x\"\\\t" + "é€";
        Registry registry = Registry.empty()
                .apply(new RegistryChange.Put(RegistryEntry.file(RelativePath.of("été/\"citation\".txt"), DATE_A, DATE_A)));
        view.render(Profile.builder().name("p").sideA(URI.create("file:///a/")).sideB(URI.create("file:///b/"))
                .exclude(pattern).registry(registry).build());

        String json = console.text();
        assertTrue(json.chars().allMatch(c -> c == '\n' || (c >= 0x20 && c < 0x7F)), "sortie non ASCII : " + json);
        assertTrue(json.contains("\"*" + BACKSLASH + "\"x" + BACKSLASH + "\"" + BACKSLASH + BACKSLASH + BACKSLASH + "t"
                + BACKSLASH + "u00e9" + BACKSLASH + "u20ac\""), json);
        Map<String, Object> status = JsonParser.object(json);
        assertEquals(List.of(pattern), status.get("exclusions"));
        assertEquals("été/\"citation\".txt", ((Map<?, ?>) ((List<?>) status.get("entries")).getFirst()).get("path"));
    }

    @Test
    @DisplayName("caractères hors du plan de base : deux échappements, relus à l'identique")
    void supplementaryCharacters() {
        assertEquals("\"" + BACKSLASH + "ud83d" + BACKSLASH + "udcc1\"", Json.string(new String(Character.toChars(0x1F4C1))));
        assertEquals("\"" + BACKSLASH + "u0001" + BACKSLASH + "u007f" + BACKSLASH + "b" + BACKSLASH + "f"
                + BACKSLASH + "r" + BACKSLASH + "n\"", Json.string("\u0001\u007f\b\f\r\n"));
        assertEquals(new String(Character.toChars(0x1F4C1)),
                JsonParser.parse(Json.string(new String(Character.toChars(0x1F4C1)))));
        assertEquals("[]", Json.strings(List.of()));
    }
}
