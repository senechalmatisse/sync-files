package fr.univrouen.filesync.domain.change;

import static fr.univrouen.filesync.domain.change.FileStatus.ABSENT;
import static fr.univrouen.filesync.domain.change.FileStatus.CHANGED;
import static fr.univrouen.filesync.domain.change.FileStatus.UNCHANGED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Classement d'un côté avec les symboles du sujet, selon la précision des dates de chaque côté.
 */
@DisplayName("Classement +, = et ⊥")
class StatusClassifierTest {

    private static final RelativePath PATH = RelativePath.of("f.txt");
    private static final Instant RECORDED = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant SAME_SECOND = Instant.parse("2026-01-01T10:00:00.900Z");

    private final StatusClassifier classifier =
            new StatusClassifier(ExactDateDetector.INSTANCE, SecondPrecisionDateDetector.INSTANCE);

    @Test
    @DisplayName("absent : ⊥ ; présent sans entrée au registre : +")
    void absentAndNew() {
        assertEquals(ABSENT, classifier.classify(Side.A, Optional.empty(), recorded()));
        assertEquals(CHANGED, classifier.classify(Side.A, file(RECORDED), Optional.empty()));
    }

    @Test
    @DisplayName("même date que le registre : = ; autre date, même plus ancienne : + (§2.1)")
    void dateAgainstRegistry() {
        assertEquals(UNCHANGED, classifier.classify(Side.A, file(RECORDED), recorded()));
        assertEquals(CHANGED, classifier.classify(Side.A, file(RECORDED.plusSeconds(60)), recorded()));
        assertEquals(CHANGED, classifier.classify(Side.A, file(RECORDED.minusSeconds(60)), recorded()));
    }

    @Test
    @DisplayName("chaque côté compare à sa précision : exacte pour A, à la seconde pour B")
    void eachSideUsesItsOwnPrecision() {
        assertEquals(CHANGED, classifier.classify(Side.A, file(SAME_SECOND), recorded()));
        assertEquals(UNCHANGED, classifier.classify(Side.B, file(SAME_SECOND), recorded()));
    }

    @Test
    @DisplayName("un dossier est = si le registre le connaît comme dossier, + sinon")
    void directoriesDependOnPresenceOnly() {
        Optional<FileNode> directory = Optional.of(new DirectoryEntry(PATH, List.of()));

        assertEquals(UNCHANGED, classifier.classify(Side.A, directory, Optional.of(RegistryEntry.directory(PATH))));
        assertEquals(CHANGED, classifier.classify(Side.A, directory, recorded()));
        assertEquals(CHANGED, classifier.classify(Side.A, file(RECORDED), Optional.of(RegistryEntry.directory(PATH))));
    }

    @Test
    @DisplayName("deux stratégies combinées comparent à la précision la plus grossière")
    void combinedDetectorUsesCoarsestPrecision() {
        ChangeDetector between = ExactDateDetector.INSTANCE.or(SecondPrecisionDateDetector.INSTANCE);

        assertTrue(between.sameDate(SAME_SECOND, RECORDED));
        assertFalse(between.sameDate(RECORDED.plusSeconds(1), RECORDED));
        assertFalse(ExactDateDetector.INSTANCE.sameDate(SAME_SECOND, RECORDED));
    }

    private static Optional<FileNode> file(Instant date) {
        return Optional.of(new FileEntry(PATH, new FileMetadata(date, 3)));
    }

    private static Optional<RegistryEntry> recorded() {
        return Optional.of(RegistryEntry.file(PATH, RECORDED, RECORDED));
    }
}
