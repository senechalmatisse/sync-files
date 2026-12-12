package fr.univrouen.filesync.testsupport;

import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.port.ProfileRepositoryContractTest;

import org.junit.jupiter.api.DisplayName;

/**
 * Le dépôt en mémoire suit le même contrat que le dépôt de fichiers {@code .sync}.
 */
@DisplayName("Contrat ProfileRepository : en mémoire")
class InMemoryProfileRepositoryContractTest extends ProfileRepositoryContractTest {

    @Override
    protected ProfileRepository newEmptyRepository() {
        return new InMemoryProfileRepository();
    }
}
