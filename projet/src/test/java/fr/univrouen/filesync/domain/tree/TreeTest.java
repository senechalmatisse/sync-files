package fr.univrouen.filesync.domain.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Arborescence et visiteurs à double répartition.
 */
@DisplayName("Arborescence et visiteurs")
class TreeTest {

    private static final FileMetadata META = new FileMetadata(Instant.parse("2026-01-01T10:00:00Z"), 10);

    private static final DirectoryEntry ROOT = DirectoryEntry.root(List.of(
            new FileEntry(RelativePath.of("b.txt"), META),
            new DirectoryEntry(RelativePath.of("docs"), List.of(
                    new FileEntry(RelativePath.of("docs/c.txt"), META),
                    new DirectoryEntry(RelativePath.of("docs/vide"), List.of()))),
            new FileEntry(RelativePath.of("a.txt"), META)));

    @Test
    @DisplayName("un dossier n'accepte que ses enfants directs, chacun une seule fois")
    void directoryValidatesChildren() {
        FileEntry deep = new FileEntry(RelativePath.of("docs/c.txt"), META);
        FileEntry top = new FileEntry(RelativePath.of("a.txt"), META);

        assertThrows(IllegalArgumentException.class, () -> DirectoryEntry.root(List.of(deep)));
        assertThrows(IllegalArgumentException.class, () -> DirectoryEntry.root(List.of(top, top)));
        assertThrows(IllegalArgumentException.class, () -> new FileEntry(RelativePath.ROOT, META));
        assertEquals(List.of(RelativePath.of("a.txt"), RelativePath.of("b.txt"), RelativePath.of("docs")),
                ROOT.children().stream().map(FileNode::path).toList());
    }

    @Test
    @DisplayName("l'instantané contient tous les éléments, racine exclue")
    void snapshotFlattensTheTree() {
        Snapshot snapshot = Snapshot.of(ROOT);

        assertEquals(List.of(RelativePath.of("a.txt"), RelativePath.of("b.txt"), RelativePath.of("docs"),
                RelativePath.of("docs/c.txt"), RelativePath.of("docs/vide")), new ArrayList<>(snapshot.paths()));
        assertInstanceOf(DirectoryEntry.class, snapshot.node(RelativePath.of("docs/vide")).orElseThrow());
        assertEquals(Optional.empty(), snapshot.node(RelativePath.of("absent")));
        assertEquals(0, Snapshot.empty().size());
    }

    @Test
    @DisplayName("les statistiques comptent fichiers, dossiers et octets")
    void statisticsVisitorCounts() {
        assertEquals(new Statistics(3, 2, 30), ROOT.accept(StatisticsVisitor.INSTANCE));
    }

    @Test
    @DisplayName("la double répartition appelle la méthode du bon type d'élément")
    void doubleDispatch() {
        FileNodeVisitor<String> kind = new FileNodeVisitor<>() {
            @Override
            public String visitFile(FileEntry file) {
                return "fichier " + file.path();
            }

            @Override
            public String visitDirectory(DirectoryEntry directory) {
                return "dossier " + directory.path();
            }
        };

        List<String> kinds = new ArrayList<>();
        for (FileNode child : ROOT.children()) {
            kinds.add(child.accept(kind));
        }
        assertEquals(List.of("fichier a.txt", "fichier b.txt", "dossier docs"), kinds);
    }
}
