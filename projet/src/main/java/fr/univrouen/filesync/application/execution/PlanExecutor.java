package fr.univrouen.filesync.application.execution;

import fr.univrouen.filesync.application.conflict.ConflictResolutionStrategy;
import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncListener;
import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryChange;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Exécute un plan : rôle d'Invoker pour les actions, de Subject pour les écouteurs
 * et de Context pour la stratégie de conflit.
 *
 * <ol>
 *   <li>Tous les conflits reçoivent leur réponse avant la moindre écriture.</li>
 *   <li>Chaque action s'exécute dans l'ordre du plan ; un échec n'arrête pas les suivantes.</li>
 *   <li>Le registre ne retient que les actions réussies, appliquées en une fois à la fin :
 *       l'enregistrer reste l'affaire de l'appelant, une seule fois par sync.</li>
 * </ol>
 */
public final class PlanExecutor {

    private final List<SyncListener> listeners;

    /**
     * Crée l'exécuteur et ses écouteurs.
     *
     * @param listeners les écouteurs, prévenus dans cet ordre
     */
    public PlanExecutor(List<? extends SyncListener> listeners) {
        this.listeners = List.copyOf(listeners);
    }

    /**
     * Résultat d'une exécution.
     *
     * @param plan     le plan exécuté, conflits résolus
     * @param registry le registre mis à jour, daté du sync
     * @param results  le résultat de chaque action, dans l'ordre du plan
     */
    public record Execution(SyncPlan plan, Registry registry, List<ActionResult> results) {

        /** Fige la liste. */
        public Execution {
            Objects.requireNonNull(plan, "plan");
            Objects.requireNonNull(registry, "registry");
            results = List.copyOf(results);
        }
    }

    /**
     * Exécute un plan, action par action, en publiant chaque résultat.
     *
     * @param plan     le plan, conflits compris
     * @param replicas les deux côtés
     * @param registry le registre au début du sync
     * @param strategy la réponse à chaque conflit
     * @param now      date du sync, notée dans le registre
     * @return le plan exécuté, le registre mis à jour et le résultat de chaque action
     */
    public Execution execute(SyncPlan plan, Replicas replicas, Registry registry,
                             ConflictResolutionStrategy strategy, Instant now) {
        SyncPlan resolved = plan.resolveConflicts(strategy::resolve);
        publish(new SyncEvent.PlanReady(resolved));
        List<ActionResult> results = new ArrayList<>();
        List<RegistryChange> changes = new ArrayList<>();
        for (SyncAction action : resolved.actions()) {
            ActionResult result = action.execute(replicas);
            results.add(result);
            if (result instanceof ActionResult.Success success) {
                changes.add(success.change());
            }
            publish(new SyncEvent.ActionDone(result));
        }
        return new Execution(resolved, registry.applyAll(changes).withLastSync(now), results);
    }

    /**
     * Publie un événement à tous les écouteurs.
     *
     * @param event un événement à transmettre à tous les écouteurs
     */
    public void publish(SyncEvent event) {
        for (SyncListener listener : listeners) {
            listener.on(event);
        }
    }
}
