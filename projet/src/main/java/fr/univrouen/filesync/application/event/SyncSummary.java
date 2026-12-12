package fr.univrouen.filesync.application.event;

import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.Conflict;

import java.util.List;

/**
 * Bilan d'un sync : ce qui a été fait, ce qui a échoué, et les conflits restés sans réponse.
 *
 * @param dryRun             {@code true} pour une simulation : rien n'a été modifié
 * @param copied             fichiers copiés
 * @param deleted            fichiers supprimés
 * @param directoriesCreated dossiers créés
 * @param directoriesDeleted dossiers supprimés
 * @param bothVersionsKept   conflits résolus en gardant les deux versions
 * @param datesNotKept       fichiers écrits dont le côté n'a pas gardé la date d'origine, à la
 *                           seconde près (serveur qui date lui-même ce qu'il reçoit)
 * @param failures           actions en échec, avec leur cause
 * @param unresolved         conflits restés sans réponse
 */
public record SyncSummary(boolean dryRun, int copied, int deleted, int directoriesCreated, int directoriesDeleted,
                          int bothVersionsKept, int datesNotKept, List<ActionResult.Failure> failures,
                          List<Conflict> unresolved) {

    /** Issue d'un sync, qui décide du code retour. */
    public enum Outcome {
        /** Tout est synchronisé. */
        SUCCESS,
        /** Au moins une action a échoué ; les autres ont été faites. */
        FAILURES,
        /** Au moins un conflit attend une réponse ; le reste est synchronisé. */
        UNRESOLVED_CONFLICTS
    }

    /** Fige les listes. */
    public SyncSummary {
        failures = List.copyOf(failures);
        unresolved = List.copyOf(unresolved);
    }

    /**
     * Rend l'issue du sync.
     *
     * @return l'issue : un échec l'emporte sur un conflit non résolu
     */
    public Outcome outcome() {
        if (!failures.isEmpty()) {
            return Outcome.FAILURES;
        }
        return unresolved.isEmpty() ? Outcome.SUCCESS : Outcome.UNRESOLVED_CONFLICTS;
    }

    /**
     * Rend le nombre de modifications.
     *
     * @return le nombre de modifications faites, ou prévues en simulation
     */
    public int changes() {
        return copied + deleted + directoriesCreated + directoriesDeleted + bothVersionsKept;
    }
}
