package fr.univrouen.filesync.application.conflict;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.SyncAction;

import java.util.Optional;

/**
 * Laisse chaque conflit sans réponse : aucune des deux versions n'est touchée. Politique
 * {@code skip}, et comportement d'une simulation. Singleton sans état.
 */
public enum SkipConflicts implements ConflictResolutionStrategy {

    /** L'unique instance. */
    INSTANCE;

    @Override
    public Optional<SyncAction> resolve(Conflict conflict) {
        return Optional.empty();
    }
}
