package fr.univrouen.filesync.application.conflict;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.SyncAction;

import java.util.Optional;

/**
 * Garde la version la plus récente et la copie sur l'autre côté (politique {@code newest}). Un
 * conflit entre un fichier et un dossier reste sans réponse. Singleton sans état.
 */
public enum NewestWins implements ConflictResolutionStrategy {

    /** L'unique instance. */
    INSTANCE;

    @Override
    public Optional<SyncAction> resolve(Conflict conflict) {
        return conflict.newerSide().flatMap(conflict::keep);
    }
}
