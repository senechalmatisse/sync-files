package fr.univrouen.filesync.domain.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Chemins relatifs, entrées et registre.
 */
@DisplayName("État : chemins et registre")
class StateTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-02-01T10:00:00Z");

    @ParameterizedTest(name = "\"{0}\" est refusé")
    @ValueSource(strings = {"/docs", "docs/", "docs//f.txt", "./f.txt", "docs/../f.txt", ".."})
    @DisplayName("un chemin absolu, avec segment vide, . ou .. est refusé")
    void invalidPathsAreRejected(String path) {
        assertThrows(IllegalArgumentException.class, () -> RelativePath.of(path));
    }

    @ParameterizedTest(name = "caractère U+{0} refusé")
    @ValueSource(strings = {"0000", "0001", "0009", "000A", "000D", "001B", "007F", "D800", "DC00", "FFFE", "FFFF"})
    @DisplayName("un nom avec caractère de contrôle ou non-caractère est refusé, et le message reste affichable")
    void controlCharactersAreRejected(String hexCode) {
        String name = "a" + (char) Integer.parseInt(hexCode, 16) + "b.txt";

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> RelativePath.of("docs/" + name));

        assertTrue(refused.getMessage().contains("\\u" + hexCode), refused.getMessage());
        assertTrue(refused.getMessage().codePoints().noneMatch(c -> c < 0x20 || c == 0x7F),
                "le message ne doit contenir aucun caractère de contrôle : " + refused.getMessage());
    }

    @Test
    @DisplayName("espaces, accents, symboles XML et émojis sont des noms valides")
    void unusualButValidNamesAreAccepted() {
        for (String name : List.of(" début et fin ", "été & <hiver> \"'", "ação", "😀.png", "a\\b", "100%.txt")) {
            assertEquals(name, RelativePath.of("docs/" + name).name());
        }
        assertEquals("a\\u001Bb", RelativePath.printable("a\u001Bb"));
    }

    @Test
    @DisplayName("parent, nom, profondeur et enfants d'un chemin")
    void pathNavigation() {
        RelativePath path = RelativePath.of("docs/sub/f.txt");

        assertEquals("f.txt", path.name());
        assertEquals(3, path.depth());
        assertEquals(Optional.of(RelativePath.of("docs/sub")), path.parent());
        assertEquals(Optional.of(RelativePath.ROOT), RelativePath.of("f.txt").parent());
        assertEquals(Optional.empty(), RelativePath.ROOT.parent());
        assertEquals(path, RelativePath.of("docs/sub").resolve("f.txt"));
        assertEquals(RelativePath.of("a"), RelativePath.ROOT.resolve("a"));
        assertThrows(IllegalArgumentException.class, () -> RelativePath.ROOT.resolve("a/b"));
    }

    @Test
    @DisplayName("un dossier est ancêtre de son contenu, pas d'un voisin au nom proche")
    void ancestors() {
        RelativePath docs = RelativePath.of("docs");

        assertTrue(docs.isAncestorOf(RelativePath.of("docs/sub/f.txt")));
        assertTrue(RelativePath.ROOT.isAncestorOf(docs));
        assertFalse(docs.isAncestorOf(docs));
        assertFalse(docs.isAncestorOf(RelativePath.of("docs2/f.txt")));
    }

    @Test
    @DisplayName("l'ordre des chemins place chaque dossier juste avant son contenu")
    void pathOrderKeepsSubtreesTogether() {
        List<RelativePath> paths = new ArrayList<>(List.of(
                RelativePath.of("a-c"), RelativePath.of("a/b"), RelativePath.of("a"), RelativePath.of("a/b/c")));

        paths.sort(null);

        assertEquals(List.of(RelativePath.of("a"), RelativePath.of("a/b"), RelativePath.of("a/b/c"),
                RelativePath.of("a-c")), paths);
    }

    @Test
    @DisplayName("un fichier du registre a deux dates, un dossier aucune")
    void registryEntriesAreConsistent() {
        RelativePath path = RelativePath.of("f.txt");

        assertEquals(Optional.of(T1), RegistryEntry.file(path, T0, T1).date(Side.B));
        assertEquals(Optional.empty(), RegistryEntry.directory(path).date(Side.A));
        assertThrows(IllegalArgumentException.class, () -> new RegistryEntry(path, EntryType.FILE, T0, null));
        assertThrows(IllegalArgumentException.class, () -> new RegistryEntry(path, EntryType.DIRECTORY, T0, T0));
        assertThrows(IllegalArgumentException.class, () -> RegistryEntry.directory(RelativePath.ROOT));
    }

    @Test
    @DisplayName("le registre est immuable : appliquer des changements rend un nouveau registre")
    void registryIsImmutable() {
        RelativePath kept = RelativePath.of("garde.txt");
        RelativePath removed = RelativePath.of("retire.txt");
        Registry before = Registry.of(List.of(RegistryEntry.file(kept, T0, T0), RegistryEntry.file(removed, T0, T0)), T0);

        Registry after = before.applyAll(List.of(
                new RegistryChange.Put(RegistryEntry.file(kept, T1, T1)),
                new RegistryChange.Remove(removed),
                new RegistryChange.Put(RegistryEntry.directory(RelativePath.of("docs")))));

        assertEquals(2, before.size());
        assertEquals(Optional.of(RegistryEntry.file(kept, T0, T0)), before.entry(kept));
        assertEquals(List.of(RelativePath.of("docs"), kept), new ArrayList<>(after.paths()));
        assertEquals(Optional.of(T1), after.entry(kept).orElseThrow().date(Side.A));
        assertEquals(Optional.of(T0), after.lastSync());
        assertEquals(Optional.of(T1), after.withLastSync(T1).lastSync());
    }

    @Test
    @DisplayName("le registre vide sert d'objet nul ; un chemin en double est refusé")
    void emptyRegistryAndDuplicates() {
        RelativePath path = RelativePath.of("f.txt");

        assertTrue(Registry.empty().isEmpty());
        assertEquals(Optional.empty(), Registry.empty().entry(path));
        assertEquals(Optional.empty(), Registry.empty().lastSync());
        assertEquals(Registry.empty(), Registry.of(List.of(), null));
        assertThrows(IllegalArgumentException.class, () -> Registry.of(
                List.of(RegistryEntry.file(path, T0, T0), RegistryEntry.file(path, T1, T1)), null));
    }
}
