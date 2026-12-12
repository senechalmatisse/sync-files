package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.FileStoreContractTest;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.testsupport.WebDavTestServer;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;

/**
 * Le contrat du port {@code FileStore}, joué par le côté WebDAV contre le serveur de test du JDK,
 * dans les deux comportements de serveur que le client doit supporter.
 */
@Tag("webdav")
@DisplayName("Contrat FileStore : côté WebDAV")
class WebDavFileStoreContractTest {

    @Nested
    @DisplayName("serveur qui applique X-OC-MTime (comme Nextcloud)")
    class KeepingDates extends FileStoreContractTest {

        @TempDir
        Path folder;

        private WebDavTestServer server;

        @Override
        protected FileStore newEmptyStore() throws IOException {
            server = WebDavTestServer.start(folder, 0, true);
            return open(server);
        }

        @Override
        protected boolean acceptsNonAsciiNames() {
            return nonAsciiFileNames(folder);
        }

        @AfterEach
        void stopServer() {
            server.close();
        }
    }

    @Nested
    @DisplayName("serveur qui date lui-même les fichiers et redirige les collections sans « / » (comme Apache)")
    class SettingOwnDates extends FileStoreContractTest {

        @TempDir
        Path folder;

        private WebDavTestServer server;

        @Override
        protected FileStore newEmptyStore() throws IOException {
            server = WebDavTestServer.start(folder, 0, false).redirectCollectionsWithoutSlash();
            return open(server);
        }

        @Override
        protected boolean keepsRequestedDates() {
            return false;
        }

        @Override
        protected boolean acceptsNonAsciiNames() {
            return nonAsciiFileNames(folder);
        }

        @AfterEach
        void stopServer() {
            server.close();
        }
    }

    static FileStore open(WebDavTestServer server) throws IOException {
        return new WebDavReplicaFactory(CredentialsSource.NONE, CredentialsSource.NONE,
                WebDavReplicaFactory.Timeouts.STANDARD).openStore(SideLocation.of(server.baseUri()));
    }

    /** Le serveur de test range les fichiers sur le disque : il dépend de l'encodage des noms de la JVM. */
    static boolean nonAsciiFileNames(Path folder) {
        try {
            folder.resolve("é😀");
            return true;
        } catch (InvalidPathException e) {
            return false;
        }
    }
}
