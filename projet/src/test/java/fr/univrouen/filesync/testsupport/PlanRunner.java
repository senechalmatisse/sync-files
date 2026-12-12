package fr.univrouen.filesync.testsupport;

import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryChange;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Exécute un plan pour les tests, sans interaction ni affichage : chaque action dans l'ordre du
 * plan, puis les changements des actions réussies appliqués au registre en une fois.
 */
public final class PlanRunner {

    /**
     * Résultat d'une exécution.
     *
     * @param registry le registre mis à jour
     * @param results  le résultat de chaque action, dans l'ordre du plan
     */
    public record Outcome(Registry registry, List<ActionResult> results) {

        /** @return les actions qui ont échoué */
        public List<ActionResult.Failure> failures() {
            List<ActionResult.Failure> failures = new ArrayList<>();
            for (ActionResult result : results) {
                if (result instanceof ActionResult.Failure failure) {
                    failures.add(failure);
                }
            }
            return failures;
        }
    }

    private PlanRunner() {
    }

    /**
     * @param plan     le plan
     * @param replicas les deux côtés
     * @param registry le registre avant exécution
     * @param now      date du sync, notée dans le registre
     * @return le registre après exécution et le résultat de chaque action
     */
    public static Outcome run(SyncPlan plan, Replicas replicas, Registry registry, Instant now) {
        List<ActionResult> results = new ArrayList<>();
        List<RegistryChange> changes = new ArrayList<>();
        for (SyncAction action : plan.actions()) {
            ActionResult result = action.execute(replicas);
            results.add(result);
            if (result instanceof ActionResult.Success success) {
                changes.add(success.change());
            }
        }
        return new Outcome(registry.applyAll(changes).withLastSync(now), results);
    }
}
