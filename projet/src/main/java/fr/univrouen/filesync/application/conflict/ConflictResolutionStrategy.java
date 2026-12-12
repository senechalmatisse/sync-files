package fr.univrouen.filesync.application.conflict;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.SyncAction;

import java.util.Optional;

/**
 * Manière de résoudre un conflit. L'exécuteur interroge la stratégie pour tous les
 * conflits avant la moindre écriture.
 */
@FunctionalInterface
public interface ConflictResolutionStrategy {

    /**
     * Propose une résolution pour un conflit.
     *
     * @param conflict un conflit du plan
     * @return l'action qui le résout, ou vide pour le laisser sans réponse : aucun des deux
     *         fichiers n'est alors touché, et le sync se termine avec le code retour 3
     */
    Optional<SyncAction> resolve(Conflict conflict);
}
