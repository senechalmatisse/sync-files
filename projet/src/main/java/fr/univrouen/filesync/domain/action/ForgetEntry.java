package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.Objects;

/**
 * Retire du registre un chemin disparu des deux côtés.
 *
 * @param path le chemin à oublier
 */
public record ForgetEntry(RelativePath path) implements SyncAction {

    /** Vérifie le chemin. */
    public ForgetEntry {
        Objects.requireNonNull(path, "path");
    }

    @Override
    public ActionResult execute(Replicas replicas) {
        return new ActionResult.Success(this, new RegistryChange.Remove(path));
    }
}
