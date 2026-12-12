package fr.univrouen.filesync.domain.plan;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.ForgetEntry;
import fr.univrouen.filesync.domain.action.KeepBothVersions;
import fr.univrouen.filesync.domain.action.RecordEntry;
import fr.univrouen.filesync.domain.action.SyncAction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Plan de synchronisation : toutes les actions décidées, dans l'ordre où elles s'exécutent.
 * Créer les dossiers (parents d'abord), copier, enregistrer, supprimer les fichiers, supprimer
 * les dossiers vidés (enfants d'abord), oublier les chemins disparus ; les conflits non résolus viennent en dernier.
 *
 * @param actions les actions, ordonnées à la construction
 */
public record SyncPlan(List<SyncAction> actions) {

    private static final Comparator<SyncAction> EXECUTION_ORDER =
            Comparator.comparingInt(SyncPlan::phase).thenComparing(SyncPlan::comparePaths);

    /** Ordonne les actions. */
    public SyncPlan {
        List<SyncAction> ordered = new ArrayList<>(actions);
        ordered.sort(EXECUTION_ORDER);
        actions = List.copyOf(ordered);
    }

    /**
     * Crée un plan, actions rangées dans l'ordre d'exécution.
     *
     * @param actions des actions, dans n'importe quel ordre
     * @return le plan ordonné
     */
    public static SyncPlan of(Collection<? extends SyncAction> actions) {
        return new SyncPlan(List.copyOf(actions));
    }

    /**
     * Indique s'il n'y a rien à faire.
     *
     * @return {@code true} s'il n'y a rien à faire
     */
    public boolean isEmpty() {
        return actions.isEmpty();
    }

    /**
     * Rend le nombre d'actions.
     *
     * @return le nombre d'actions
     */
    public int size() {
        return actions.size();
    }

    /**
     * Rend les conflits du plan.
     *
     * @return les conflits du plan
     */
    public List<Conflict> conflicts() {
        List<Conflict> conflicts = new ArrayList<>();
        for (SyncAction action : actions) {
            if (action instanceof Conflict conflict) {
                conflicts.add(conflict);
            }
        }
        return conflicts;
    }

    /**
     * Remplace chaque conflit par sa résolution, s'il en a une.
     *
     * @param resolver la stratégie de résolution : l'action qui résout le conflit, ou vide pour le garder
     * @return le nouveau plan, réordonné
     */
    public SyncPlan resolveConflicts(Function<Conflict, Optional<SyncAction>> resolver) {
        List<SyncAction> resolved = new ArrayList<>();
        for (SyncAction action : actions) {
            if (action instanceof Conflict conflict) {
                resolved.add(resolver.apply(conflict).orElse(conflict));
            } else {
                resolved.add(action);
            }
        }
        return new SyncPlan(resolved);
    }

    private static int phase(SyncAction action) {
        return switch (action) {
            case CreateDirectory _ -> 0;
            case CopyFile _, KeepBothVersions _ -> 1;
            case RecordEntry _ -> 2;
            case DeleteFile _ -> 3;
            case DeleteDirectory _ -> 4;
            case ForgetEntry _ -> 5;
            case Conflict _ -> 6;
        };
    }

    private static int comparePaths(SyncAction first, SyncAction second) {
        int order = first.path().compareTo(second.path());
        return first instanceof DeleteDirectory ? -order : order;
    }
}
