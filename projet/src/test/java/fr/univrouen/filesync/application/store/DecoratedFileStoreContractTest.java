package fr.univrouen.filesync.application.store;

import fr.univrouen.filesync.application.event.SilentListener;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.FileStoreContractTest;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.Snapshot;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;

import java.io.IOException;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;

/**
 * Un côté enveloppé par le journal ou par la sauvegarde suit le même contrat que le côté nu :
 * les enveloppes s'empilent sans changer ce que voit le cas d'usage.
 * La simulation ({@link DryRunFileStore}) n'en fait pas partie : ne rien écrire est son rôle.
 */
@DisplayName("Contrat FileStore : côtés enveloppés")
class DecoratedFileStoreContractTest {

    @Nested
    @DisplayName("journal")
    class Logging extends FileStoreContractTest {

        @Override
        protected FileStore newEmptyStore() {
            return new LoggingFileStore(new InMemoryFileStore(), Side.A, SilentListener.INSTANCE);
        }
    }

    @Nested
    @DisplayName("reprise des échecs passagers")
    class Retrying extends FileStoreContractTest {

        @Override
        protected FileStore newEmptyStore() {
            return new RetryingFileStore(new InMemoryFileStore(), Side.A,
                    new RetryPolicy(3, Duration.ZERO, _ -> { }), SilentListener.INSTANCE);
        }
    }

    @Nested
    @DisplayName("sauvegarde, sans fichier antérieur à sauvegarder")
    class Backup extends FileStoreContractTest {

        @Override
        protected FileStore newEmptyStore() throws IOException {
            InMemoryFileStore store = new InMemoryFileStore();
            return new BackupFileStore(store, Snapshot.of(store.scan(PathSpecification.none())), "2026-12-10T12-00-00Z");
        }
    }
}
