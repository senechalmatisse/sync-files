package fr.univrouen.filesync.domain.rule;

import fr.univrouen.filesync.domain.action.SyncAction;

import java.util.List;

/**
 * Ce qu'une règle a décidé pour un chemin : aucune, une ou plusieurs actions.
 *
 * @param actions les actions décidées, éventuellement aucune
 */
public record Decision(List<SyncAction> actions) {

    /** Copie la liste. */
    public Decision {
        actions = List.copyOf(actions);
    }

    /**
     * Rend la décision de ne rien faire.
     *
     * @return la décision de ne rien faire
     */
    public static Decision nothing() {
        return new Decision(List.of());
    }

    /**
     * Crée la décision d'exécuter une action.
     *
     * @param action l'action décidée
     * @return la décision d'exécuter cette action
     */
    public static Decision of(SyncAction action) {
        return new Decision(List.of(action));
    }
}
