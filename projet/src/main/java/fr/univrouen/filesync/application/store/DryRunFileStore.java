package fr.univrouen.filesync.application.store;

import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.time.Instant;
import java.util.Objects;

/**
 * Côté en simulation : le parcours et la lecture passent, mais aucune
 * modification n'atteint le côté réel. Une écriture rend la date demandée sans même lire
 * le contenu ; suppressions et créations de dossiers ne font rien. Le même exécuteur que pour un
 * vrai sync produit ainsi le même compte rendu, sans rien changer.
 */
public final class DryRunFileStore extends FileStoreDecorator {

    /**
     * Enveloppe un côté pour simuler ses écritures.
     *
     * @param delegate le côté réel, protégé de toute modification
     */
    public DryRunFileStore(FileStore delegate) {
        super(delegate);
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) {
        requireNotRoot(path);
        return Objects.requireNonNull(lastModified, "lastModified");
    }

    @Override
    public void delete(RelativePath path) {
        requireNotRoot(path);
    }

    @Override
    public void createDirectory(RelativePath path) {
        requireNotRoot(path);
    }

    private static void requireNotRoot(RelativePath path) {
        if (path.isRoot()) {
            throw new IllegalArgumentException("La racine d'un côté n'est ni écrite ni supprimée");
        }
    }
}
