package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Supprime d'un côté un fichier supprimé de l'autre depuis le dernier sync, puis l'oublie.
 *
 * @param path le fichier
 * @param side le côté où il est supprimé
 */
public record DeleteFile(RelativePath path, Side side) implements SyncAction {

    /** Vérifie les composants. */
    public DeleteFile {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(side, "side");
    }

    @Override
    public ActionResult execute(Replicas replicas) {
        try {
            replicas.store(side).delete(path);
            return new ActionResult.Success(this, new RegistryChange.Remove(path));
        } catch (IOException | UncheckedIOException e) {
            return new ActionResult.Failure(this, Failures.describe(e));
        }
    }
}
