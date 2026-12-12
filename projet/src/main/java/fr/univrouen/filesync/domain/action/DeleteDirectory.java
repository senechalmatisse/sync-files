package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Supprime d'un côté un dossier supprimé de l'autre, une fois son contenu supprimé. Le plan ne
 * la prévoit que si rien ne doit rester dessous, et le côté refuse un dossier non vide : un
 * fichier dont la suppression a échoué n'est jamais emporté avec son dossier.
 *
 * @param path le dossier
 * @param side le côté où il est supprimé
 */
public record DeleteDirectory(RelativePath path, Side side) implements SyncAction {

    /** Vérifie les composants. */
    public DeleteDirectory {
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
