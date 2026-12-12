package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/**
 * Crée un dossier d'un côté : dossier apparu de l'autre côté, même vide, ou parent d'une copie.
 *
 * @param path le dossier
 * @param side le côté où il est créé
 */
public record CreateDirectory(RelativePath path, Side side) implements SyncAction {

    /** Vérifie les composants. */
    public CreateDirectory {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(side, "side");
    }

    @Override
    public ActionResult execute(Replicas replicas) {
        try {
            replicas.store(side).createDirectory(path);
            return new ActionResult.Success(this, new RegistryChange.Put(RegistryEntry.directory(path)));
        } catch (IOException | UncheckedIOException e) {
            return new ActionResult.Failure(this, Failures.describe(e));
        }
    }
}
