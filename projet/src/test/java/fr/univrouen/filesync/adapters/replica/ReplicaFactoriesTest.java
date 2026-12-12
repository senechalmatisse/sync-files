package fr.univrouen.filesync.adapters.replica;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.adapters.replica.local.LocalFileStore;
import fr.univrouen.filesync.adapters.replica.local.LocalReplicaFactory;
import fr.univrouen.filesync.domain.change.ExactDateDetector;
import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.domain.port.ReplicaFactory;
import fr.univrouen.filesync.domain.profile.SideLocation;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Choix de la fabrique d'après l'URI du côté, et ouverture d'un dossier local.
 */
@Tag("integration")
@DisplayName("Fabriques de côtés")
class ReplicaFactoriesTest {

    @TempDir
    Path folder;

    private final LocalReplicaFactory local = new LocalReplicaFactory();

    @Test
    @DisplayName("un emplacement file: ouvre le dossier local, aux dates exactes")
    void fileLocationOpensLocalFolder() throws IOException {
        Path a = Files.createDirectories(folder.resolve("A"));
        SideLocation location = SideLocation.of(a.toUri());

        ReplicaFactory factory = ReplicaFactories.of(local).factoryFor(location);

        assertSame(local, factory);
        LocalFileStore store = assertInstanceOf(LocalFileStore.class, factory.openStore(location));
        assertEquals(a.toRealPath(), store.root());
        assertSame(ExactDateDetector.INSTANCE, factory.changeDetector());
        assertEquals(a, LocalReplicaFactory.directoryOf(location));
    }

    @Test
    @DisplayName("un dossier absent ou un fichier est refusé avec un message clair")
    void missingFolderOrFileIsRefused() throws IOException {
        Path file = Files.writeString(folder.resolve("f.txt"), "f");

        NoSuchFileException missing = assertThrows(NoSuchFileException.class,
                () -> local.openStore(SideLocation.of(folder.resolve("absent").toUri())));
        FileSystemException notFolder = assertThrows(FileSystemException.class,
                () -> local.openStore(SideLocation.of(file.toUri())));

        assertTrue(missing.getMessage().contains("dossier introuvable"), missing.getMessage());
        assertTrue(notFolder.getMessage().contains("n'est pas un dossier"), notFolder.getMessage());
    }

    @Test
    @DisplayName("un schéma inconnu est refusé en le nommant ; la fabrique locale n'accepte que file:")
    void unknownSchemeIsRefused() {
        SideLocation webdav = SideLocation.of(URI.create("https://dav.example.org/B/"));

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> ReplicaFactories.of(local).factoryFor(webdav));

        assertTrue(refused.getMessage().contains("https"), refused.getMessage());
        assertFalse(local.supports(webdav));
        assertThrows(IllegalArgumentException.class, () -> LocalReplicaFactory.directoryOf(webdav));
    }

    @Test
    @DisplayName("la première fabrique qui accepte l'emplacement l'emporte ; il en faut au moins une")
    void firstSupportingFactoryWins() {
        ReplicaFactory refusesAll = new ReplicaFactory() {
            @Override
            public boolean supports(SideLocation location) {
                return false;
            }

            @Override
            public fr.univrouen.filesync.domain.port.FileStore openStore(SideLocation location) {
                throw new UnsupportedOperationException();
            }

            @Override
            public fr.univrouen.filesync.domain.change.ChangeDetector changeDetector() {
                return ExactDateDetector.INSTANCE;
            }
        };
        SideLocation location = SideLocation.of(folder.toUri());

        assertSame(local, ReplicaFactories.of(refusesAll, local).factoryFor(location));
        assertThrows(IllegalArgumentException.class, () -> new ReplicaFactories(List.of()));
    }
}
