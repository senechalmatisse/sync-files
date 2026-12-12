package fr.univrouen.filesync.domain.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exécution des actions sur des côtés en mémoire : effet sur les côtés et sur le registre.
 */
@DisplayName("Exécution des actions")
class SyncActionTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00.250Z");
    private static final RelativePath FILE = RelativePath.of("docs/f.txt");
    private static final RelativePath DIR = RelativePath.of("docs");

    private final InMemoryFileStore a = new InMemoryFileStore();
    private final InMemoryFileStore b = new InMemoryFileStore();
    private final Replicas replicas = new Replicas(a, b);

    @Test
    @DisplayName("une copie reporte contenu et date, et enregistre la date de chaque côté")
    void copyKeepsContentAndDate() {
        a.file("docs/f.txt", "contenu", T0);
        b.directory("docs");

        ActionResult result = new CopyFile(FILE, Side.A, new FileMetadata(T0, 7)).execute(replicas);

        assertEquals(new ActionResult.Success(new CopyFile(FILE, Side.A, new FileMetadata(T0, 7)),
                new RegistryChange.Put(RegistryEntry.file(FILE, T0, T0))), result);
        assertEquals(Optional.of("contenu"), b.content("docs/f.txt"));
        assertEquals(Optional.of(T0), b.modified("docs/f.txt"));
    }

    @Test
    @DisplayName("vers un côté à la seconde, le registre retient la date obtenue de ce côté")
    void copyRecordsObtainedDate() {
        InMemoryFileStore webdav = InMemoryFileStore.withSecondPrecision().directory("docs");
        a.file("docs/f.txt", "contenu", T0);

        ActionResult result = new CopyFile(FILE, Side.A, new FileMetadata(T0, 7)).execute(new Replicas(a, webdav));

        RegistryChange.Put put = assertInstanceOf(RegistryChange.Put.class,
                assertInstanceOf(ActionResult.Success.class, result).change());
        assertEquals(RegistryEntry.file(FILE, T0, Instant.parse("2026-01-01T10:00:00Z")), put.entry());
    }

    @Test
    @DisplayName("une copie de B vers A range les dates du bon côté")
    void copyFromBRecordsDatesOnTheRightSide() {
        b.file("f.txt", "b", T0);
        RelativePath path = RelativePath.of("f.txt");

        ActionResult result = new CopyFile(path, Side.B, new FileMetadata(T0, 1)).execute(replicas);

        RegistryChange.Put put = assertInstanceOf(RegistryChange.Put.class,
                assertInstanceOf(ActionResult.Success.class, result).change());
        assertEquals(RegistryEntry.file(path, T0, T0), put.entry());
        assertEquals(Optional.of("b"), a.content("f.txt"));
    }

    @Test
    @DisplayName("une copie sans dossier parent échoue sans exception et sans rien écrire")
    void copyWithoutParentFails() {
        a.file("docs/f.txt", "contenu", T0);

        ActionResult result = new CopyFile(FILE, Side.A, new FileMetadata(T0, 7)).execute(replicas);

        ActionResult.Failure failure = assertInstanceOf(ActionResult.Failure.class, result);
        assertTrue(failure.reason().contains("parent"), failure.reason());
        assertFalse(b.exists("docs/f.txt"));
    }

    @Test
    @DisplayName("une erreur de lecture de l'original devient un échec")
    void copyWithUnreadableSourceFails() {
        a.file("docs/f.txt", "contenu", T0).failOn("docs/f.txt");
        b.directory("docs");

        ActionResult result = new CopyFile(FILE, Side.A, new FileMetadata(T0, 7)).execute(replicas);

        assertInstanceOf(ActionResult.Failure.class, result);
        assertFalse(b.exists("docs/f.txt"));
    }

    @Test
    @DisplayName("une suppression retire le fichier puis l'entrée du registre")
    void deleteFileRemovesFileAndEntry() {
        b.file("docs/f.txt", "contenu", T0);

        ActionResult result = new DeleteFile(FILE, Side.B).execute(replicas);

        assertEquals(new RegistryChange.Remove(FILE), assertInstanceOf(ActionResult.Success.class, result).change());
        assertFalse(b.exists("docs/f.txt"));
    }

    @Test
    @DisplayName("un dossier non vide n'est jamais supprimé")
    void nonEmptyDirectoryIsNotDeleted() {
        b.file("docs/reste.txt", "reste", T0);

        ActionResult result = new DeleteDirectory(DIR, Side.B).execute(replicas);

        assertInstanceOf(ActionResult.Failure.class, result);
        assertTrue(b.exists("docs/reste.txt"));
    }

    @Test
    @DisplayName("un dossier vide se supprime ; un dossier se crée et s'enregistre")
    void directoriesAreCreatedAndDeleted() {
        b.directory("docs");

        assertEquals(new RegistryChange.Remove(DIR), assertInstanceOf(ActionResult.Success.class,
                new DeleteDirectory(DIR, Side.B).execute(replicas)).change());
        assertFalse(b.exists("docs"));
        assertEquals(new RegistryChange.Put(RegistryEntry.directory(DIR)), assertInstanceOf(ActionResult.Success.class,
                new CreateDirectory(DIR, Side.A).execute(replicas)).change());
        assertTrue(a.isDirectory("docs"));
    }

    @Test
    @DisplayName("enregistrer et oublier ne touchent qu'au registre")
    void registryOnlyActions() {
        RegistryEntry entry = RegistryEntry.file(FILE, T0, T0);

        assertEquals(new RegistryChange.Put(entry),
                assertInstanceOf(ActionResult.Success.class, new RecordEntry(entry).execute(replicas)).change());
        assertEquals(new RegistryChange.Remove(FILE),
                assertInstanceOf(ActionResult.Success.class, new ForgetEntry(FILE).execute(replicas)).change());
        assertTrue(a.paths().isEmpty() && b.paths().isEmpty());
    }

    @Test
    @DisplayName("un conflit non résolu n'est pas exécuté")
    void unresolvedConflictIsSkipped() {
        Conflict conflict = new Conflict(FILE, Conflict.Reason.CHANGED_ON_BOTH_SIDES,
                Optional.of(new FileEntry(FILE, new FileMetadata(T0, 1))),
                Optional.of(new FileEntry(FILE, new FileMetadata(T0.plusSeconds(5), 2))));

        ActionResult.Skipped skipped = assertInstanceOf(ActionResult.Skipped.class, conflict.execute(replicas));

        assertTrue(skipped.reason().contains("modifié des deux côtés"), skipped.reason());
        assertEquals(Optional.of(new CopyFile(FILE, Side.A, new FileMetadata(T0, 1))), conflict.keep(Side.A));
    }
}
