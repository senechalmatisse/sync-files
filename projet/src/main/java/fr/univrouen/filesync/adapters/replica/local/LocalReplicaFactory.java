package fr.univrouen.filesync.adapters.replica.local;

import fr.univrouen.filesync.domain.change.ChangeDetector;
import fr.univrouen.filesync.domain.change.ExactDateDetector;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.ReplicaFactory;
import fr.univrouen.filesync.domain.profile.SideLocation;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Fabrique du côté local (ConcreteFactory de l'Abstract Factory {@link ReplicaFactory}) : un
 * emplacement {@code file:} devient un {@link LocalFileStore}, dont les dates se comparent
 * exactement, puisque le système de fichiers rend la date qu'on lui a donnée, à sa précision près.
 */
public final class LocalReplicaFactory implements ReplicaFactory {

    /** Schéma d'URI des dossiers locaux. */
    public static final String SCHEME = "file";

    /** Crée la fabrique des côtés locaux ; elle n'a pas d'état. */
    public LocalReplicaFactory() {
        // rien à préparer
    }

    @Override
    public boolean supports(SideLocation location) {
        return SCHEME.equals(location.scheme());
    }

    /**
     * @throws NoSuchFileException      si le dossier n'existe pas
     * @throws FileSystemException      si l'emplacement n'est pas un dossier
     * @throws IllegalArgumentException si l'emplacement n'est pas une URI {@code file:} utilisable
     */
    @Override
    public FileStore openStore(SideLocation location) throws IOException {
        Path directory = directoryOf(location);
        if (!Files.exists(directory)) {
            throw new NoSuchFileException(directory.toString(), null, "dossier introuvable");
        }
        if (!Files.isDirectory(directory)) {
            throw new FileSystemException(directory.toString(), null, "n'est pas un dossier");
        }
        return new LocalFileStore(directory);
    }

    @Override
    public ChangeDetector changeDetector() {
        return ExactDateDetector.INSTANCE;
    }

    /**
     * Rend le dossier désigné par un emplacement {@code file:}.
     *
     * @param location un emplacement {@code file:}
     * @return le dossier local correspondant
     * @throws IllegalArgumentException si l'emplacement n'est pas un dossier local de ce système,
     *                                  par exemple {@code file://serveur/partage/} hors de Windows
     */
    public static Path directoryOf(SideLocation location) {
        if (!SCHEME.equals(location.scheme())) {
            throw new IllegalArgumentException("Emplacement non local : " + location);
        }
        try {
            return Path.of(location.uri());
        } catch (IllegalArgumentException | FileSystemNotFoundException e) {
            throw new IllegalArgumentException("Emplacement local invalide : " + location + " (" + e.getMessage() + ")", e);
        }
    }
}
