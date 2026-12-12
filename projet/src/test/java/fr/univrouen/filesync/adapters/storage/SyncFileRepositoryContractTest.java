package fr.univrouen.filesync.adapters.storage;

import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.port.ProfileRepositoryContractTest;

import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;

/**
 * Le dépôt de fichiers {@code .sync} respecte le contrat du port, dans un vrai dossier d'état.
 */
@Tag("integration")
@DisplayName("Contrat ProfileRepository : fichiers .sync")
class SyncFileRepositoryContractTest extends ProfileRepositoryContractTest {

    @TempDir
    Path stateFolder;

    @Override
    protected ProfileRepository newEmptyRepository() {
        return new SyncFileRepository(stateFolder.resolve("etat"));
    }
}
