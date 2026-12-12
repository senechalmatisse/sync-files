package fr.univrouen.filesync.adapters.replica.local;

import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.FileStoreContractTest;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;

/**
 * Le côté local respecte le contrat du port, sur un vrai dossier temporaire.
 */
@Tag("integration")
@DisplayName("Contrat FileStore : dossier local")
class LocalFileStoreContractTest extends FileStoreContractTest {

    @TempDir
    Path folder;

    @Override
    protected FileStore newEmptyStore() throws IOException {
        return new LocalFileStore(folder);
    }

    /** Le côté local écrit les noms que le système de fichiers sait représenter tels quels. */
    @Override
    protected boolean acceptsName(String name) {
        try {
            return folder.resolve(name).getFileName().toString().equals(name);
        } catch (InvalidPathException e) {
            return false;
        }
    }

    @Override
    protected boolean acceptsNonAsciiNames() {
        try {
            folder.resolve("é😀");
            return true;
        } catch (InvalidPathException e) {
            return false;
        }
    }
}
