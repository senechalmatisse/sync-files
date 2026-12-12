package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.state.RegistryChange;

import java.util.Objects;

/**
 * Résultat de l'exécution d'une action, agrégé dans le bilan du sync.
 */
public sealed interface ActionResult {

    /**
     * Rend l'action exécutée.
     *
     * @return l'action exécutée
     */
    SyncAction action();

    /**
     * L'action a réussi.
     *
     * @param action l'action
     * @param change l'effet sur le registre, appliqué à la fin du sync
     */
    record Success(SyncAction action, RegistryChange change) implements ActionResult {

        /** Vérifie les composants. */
        public Success {
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(change, "change");
        }
    }

    /**
     * L'action a échoué ; le registre garde l'état précédent pour ce chemin.
     *
     * @param action l'action
     * @param reason la cause, à afficher
     */
    record Failure(SyncAction action, String reason) implements ActionResult {

        /** Vérifie les composants. */
        public Failure {
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * L'action n'a pas été exécutée : un conflit resté sans réponse.
     *
     * @param action l'action
     * @param reason la raison, à afficher
     */
    record Skipped(SyncAction action, String reason) implements ActionResult {

        /** Vérifie les composants. */
        public Skipped {
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
