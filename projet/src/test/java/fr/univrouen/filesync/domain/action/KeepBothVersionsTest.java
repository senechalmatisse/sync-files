package fr.univrouen.filesync.domain.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Conservation des deux versions d'un conflit (macro-commande), et aides de {@link Conflict}.
 */
@DisplayName("Garder les deux versions d'un conflit")
class KeepBothVersionsTest {

    private static final Instant OLDER = Instant.parse("2026-03-01T10:00:00.111Z");
    private static final Instant NEWER = Instant.parse("2026-03-02T10:00:00.222Z");
    private static final RelativePath PATH = RelativePath.of("docs/notes.txt");
    private static final RelativePath COPY = RelativePath.of("docs/notes (conflit B 2026-03-02).txt");

    private final InMemoryFileStore a = new InMemoryFileStore().file("docs/notes.txt", "version A", NEWER);
    private final InMemoryFileStore b = new InMemoryFileStore().file("docs/notes.txt", "version B", OLDER);
    private final Replicas replicas = new Replicas(a, b);
    private final Conflict conflict = new Conflict(PATH, Conflict.Reason.CHANGED_ON_BOTH_SIDES,
            Optional.of(new FileEntry(PATH, new FileMetadata(NEWER, 9))),
            Optional.of(new FileEntry(PATH, new FileMetadata(OLDER, 9))));

    @Test
    @DisplayName("la version gardée remplace l'autre ; l'autre est copiée des deux côtés, dates comprises")
    void bothVersionsEndUpOnBothSides() {
        SyncAction action = conflict.keepBoth(Side.A, COPY).orElseThrow();

        ActionResult result = action.execute(replicas);

        assertInstanceOf(ActionResult.Success.class, result);
        for (InMemoryFileStore side : List.of(a, b)) {
            assertEquals(Optional.of("version A"), side.content("docs/notes.txt"));
            assertEquals(Optional.of(NEWER), side.modified("docs/notes.txt"));
            assertEquals(Optional.of("version B"), side.content(COPY.value()));
            assertEquals(Optional.of(OLDER), side.modified(COPY.value()));
        }
        Registry registry = Registry.empty().apply(((ActionResult.Success) result).change());
        assertEquals(RegistryEntry.file(PATH, NEWER, NEWER), registry.entry(PATH).orElseThrow());
        assertEquals(RegistryEntry.file(COPY, OLDER, OLDER), registry.entry(COPY).orElseThrow());
    }

    @Test
    @DisplayName("si la mise à l'abri échoue, la version écartée n'est jamais écrasée")
    void failureNeverOverwritesTheSetAsideVersion() {
        a.failOn(COPY.value());

        ActionResult result = conflict.keepBoth(Side.A, COPY).orElseThrow().execute(replicas);

        assertInstanceOf(ActionResult.Failure.class, result);
        assertEquals(Optional.of("version B"), b.content("docs/notes.txt"), "version de B écrasée");
    }

    @Test
    @DisplayName("la version la plus récente est celle du côté à la date la plus grande")
    void newerSideComparesDates() {
        assertEquals(Optional.of(Side.A), conflict.newerSide());
        Conflict sameDates = new Conflict(PATH, Conflict.Reason.CHANGED_ON_BOTH_SIDES,
                Optional.of(new FileEntry(PATH, new FileMetadata(NEWER, 1))),
                Optional.of(new FileEntry(PATH, new FileMetadata(NEWER, 2))));
        assertEquals(Optional.empty(), sameDates.newerSide());
    }

    @Test
    @DisplayName("un conflit entre un fichier et un dossier n'a ni version plus récente ni double version")
    void fileAgainstDirectoryCannotKeepBoth() {
        Conflict mismatch = new Conflict(PATH, Conflict.Reason.FILE_AND_DIRECTORY,
                Optional.of(new FileEntry(PATH, new FileMetadata(NEWER, 1))),
                Optional.of(new DirectoryEntry(PATH, List.of())));

        assertEquals(Optional.empty(), mismatch.newerSide());
        assertEquals(Optional.empty(), mismatch.keepBoth(Side.A, COPY));
        assertEquals(Optional.empty(), mismatch.keep(Side.A));
    }

    @Test
    @DisplayName("la copie a un autre nom, dans le même dossier")
    void copyMustBeASiblingWithAnotherName() {
        FileMetadata metadata = new FileMetadata(NEWER, 1);
        assertThrows(IllegalArgumentException.class,
                () -> new KeepBothVersions(PATH, Side.A, PATH, metadata, metadata));
        assertThrows(IllegalArgumentException.class,
                () -> new KeepBothVersions(PATH, Side.A, RelativePath.of("ailleurs/notes.txt"), metadata, metadata));
    }

    @Test
    @DisplayName("un lot de changements s'applique dans l'ordre, et n'est jamais vide")
    void batchAppliesInOrder() {
        RelativePath f = RelativePath.of("f.txt");
        Registry registry = Registry.empty().apply(new RegistryChange.Batch(List.of(
                new RegistryChange.Put(RegistryEntry.file(f, OLDER, OLDER)),
                new RegistryChange.Remove(f),
                new RegistryChange.Batch(List.of(new RegistryChange.Put(RegistryEntry.file(f, NEWER, NEWER)))))));

        assertEquals(RegistryEntry.file(f, NEWER, NEWER), registry.entry(f).orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> new RegistryChange.Batch(List.of()));
        assertEquals(new RegistryChange.Batch(List.of(new RegistryChange.Remove(f))).path(), f);
        assertFalse(registry.isEmpty());
    }
}
