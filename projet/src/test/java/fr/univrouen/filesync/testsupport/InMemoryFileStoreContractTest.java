package fr.univrouen.filesync.testsupport;

import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.FileStoreContractTest;

import org.junit.jupiter.api.DisplayName;

/**
 * Le double en mémoire suit le même contrat que les vrais côtés : les tests du domaine qui
 * l'utilisent valent donc pour eux.
 */
@DisplayName("Contrat FileStore : côté en mémoire")
class InMemoryFileStoreContractTest extends FileStoreContractTest {

    @Override
    protected FileStore newEmptyStore() {
        return new InMemoryFileStore();
    }
}
