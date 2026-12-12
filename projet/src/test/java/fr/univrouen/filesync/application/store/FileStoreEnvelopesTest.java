package fr.univrouen.filesync.application.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncEvent.StoreAccess.Operation;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.Snapshot;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Proxy de simulation et Decorators d'un côté.
 */
@DisplayName("Enveloppes d'un côté : simulation, sauvegarde, journal")
class FileStoreEnvelopesTest {

    private static final Instant OLD = Instant.parse("2025-05-05T05:05:05.555Z");
    private static final Instant NEW = Instant.parse("2026-06-06T06:06:06Z");
    private static final String STAMP = "2026-12-10T12-00-00Z";

    private final InMemoryFileStore store = new InMemoryFileStore()
            .file("docs/f.txt", "ancienne", OLD)
            .file("g.txt", "à supprimer", OLD);

    @Test
    @DisplayName("simulation : lecture et parcours passent, aucune modification n'atteint le côté")
    void dryRunNeverModifies() throws IOException {
        DryRunFileStore dryRun = new DryRunFileStore(store);
        List<String> before = store.paths();

        Instant obtained = dryRun.write(RelativePath.of("docs/f.txt"), unreadable(), NEW);
        dryRun.delete(RelativePath.of("g.txt"));
        dryRun.createDirectory(RelativePath.of("nouveau"));

        assertEquals(NEW, obtained, "date annoncée");
        assertEquals(before, store.paths());
        assertEquals(Optional.of("ancienne"), store.content("docs/f.txt"));
        assertEquals(store.snapshot(), Snapshot.of(dryRun.scan(PathSpecification.none())));
        assertThrows(IllegalArgumentException.class, () -> dryRun.delete(RelativePath.ROOT));
    }

    @Test
    @DisplayName("sauvegarde : un fichier remplacé ou supprimé est d'abord copié, avec sa date")
    void backupSavesReplacedAndDeletedFiles() throws IOException {
        BackupFileStore backup = new BackupFileStore(store, store.snapshot(), STAMP);

        backup.write(RelativePath.of("docs/f.txt"), content("nouvelle"), NEW);
        backup.delete(RelativePath.of("g.txt"));
        backup.write(RelativePath.of("nouveau.txt"), content("neuf"), NEW);

        String root = ".filesync-backup/" + STAMP + "/";
        assertEquals(Optional.of("nouvelle"), store.content("docs/f.txt"));
        assertEquals(Optional.of("ancienne"), store.content(root + "docs/f.txt"));
        assertEquals(Optional.of(OLD), store.modified(root + "docs/f.txt"));
        assertEquals(Optional.of("à supprimer"), store.content(root + "g.txt"));
        assertFalse(store.exists("g.txt"));
        assertFalse(store.exists(root + "nouveau.txt"), "un fichier nouveau n'a rien à sauvegarder");
        assertEquals(RelativePath.of(".filesync-backup/" + STAMP), backup.backupRoot());
    }

    @Test
    @DisplayName("sauvegarde impossible : le fichier n'est ni remplacé ni supprimé")
    void failedBackupProtectsTheFile() {
        store.failOn(".filesync-backup/" + STAMP + "/g.txt");
        BackupFileStore backup = new BackupFileStore(store, store.snapshot(), STAMP);

        assertThrows(IOException.class, () -> backup.delete(RelativePath.of("g.txt")));
        assertThrows(IOException.class, () -> backup.write(RelativePath.of("g.txt"), content("x"), NEW));

        assertEquals(Optional.of("à supprimer"), store.content("g.txt"));
    }

    @Test
    @DisplayName("journal : chaque opération est publiée à l'écouteur, puis transmise telle quelle")
    void loggingPublishesThenDelegates() throws IOException {
        List<SyncEvent> events = new ArrayList<>();
        LoggingFileStore logging = new LoggingFileStore(store, Side.B, events::add);

        logging.scan(PathSpecification.none());
        Instant obtained = logging.write(RelativePath.of("h.txt"), content("h"), NEW);
        logging.createDirectory(RelativePath.of("d"));
        logging.delete(RelativePath.of("g.txt"));
        try (InputStream in = logging.read(RelativePath.of("h.txt"))) {
            assertEquals("h", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }

        assertEquals(NEW, obtained);
        assertTrue(store.isDirectory("d"));
        assertFalse(store.exists("g.txt"));
        assertEquals(List.of(
                access(Operation.SCAN, ""), access(Operation.WRITE, "h.txt"), access(Operation.CREATE_DIRECTORY, "d"),
                access(Operation.DELETE, "g.txt"), access(Operation.READ, "h.txt")), events);
    }

    @Test
    @DisplayName("journal : une opération refusée par le côté est publiée, puis son erreur remonte")
    void loggingPublishesFailedOperations() {
        List<SyncEvent> events = new ArrayList<>();
        store.failOn("g.txt");
        LoggingFileStore logging = new LoggingFileStore(store, Side.B, events::add);

        assertThrows(IOException.class, () -> logging.delete(RelativePath.of("g.txt")));

        assertEquals(List.of(access(Operation.DELETE, "g.txt")), events);
    }

    @Test
    @DisplayName("journal : une date non gardée à la seconde près est publiée après l'écriture")
    void loggingPublishesDatesNotKept() throws IOException {
        List<SyncEvent> events = new ArrayList<>();
        InMemoryFileStore server = new InMemoryFileStore().settingOwnDates(NEW);
        LoggingFileStore logging = new LoggingFileStore(server, Side.B, events::add);

        logging.write(RelativePath.of("f.txt"), content("f"), OLD);
        logging.write(RelativePath.of("g.txt"), content("g"), NEW.plusMillis(900));

        assertEquals(List.of(access(Operation.WRITE, "f.txt"),
                new SyncEvent.DateNotKept(Side.B, RelativePath.of("f.txt"), OLD, NEW),
                access(Operation.WRITE, "g.txt")), events, "même seconde pour g.txt : pas d'écart");
    }

    private static SyncEvent access(Operation operation, String path) {
        return new SyncEvent.StoreAccess(Side.B, operation, RelativePath.of(path));
    }

    private static FileContent content(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new FileContent() {
            @Override
            public InputStream open() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public long size() {
                return bytes.length;
            }
        };
    }

    /** Contenu qu'il est interdit d'ouvrir : la simulation ne doit rien lire. */
    private static FileContent unreadable() {
        return new FileContent() {
            @Override
            public InputStream open() {
                throw new AssertionError("la simulation a lu le contenu");
            }

            @Override
            public long size() {
                return 3;
            }
        };
    }
}
