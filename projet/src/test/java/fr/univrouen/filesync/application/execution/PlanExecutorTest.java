package fr.univrouen.filesync.application.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exécution d'un plan : conflits d'abord, puis chaque action, registre des seules réussites.
 */
@DisplayName("Exécution d'un plan")
class PlanExecutorTest {

    private static final Instant T1 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-01-02T10:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    private final InMemoryFileStore a = new InMemoryFileStore()
            .file("ok.txt", "ok", T1).file("ko.txt", "ko", T1).file("c.txt", "c de A", T2);
    private final InMemoryFileStore b = new InMemoryFileStore().file("c.txt", "c de B", T1).failOn("ko.txt");
    private final List<SyncEvent> events = new ArrayList<>();
    private final PlanExecutor executor = new PlanExecutor(List.of(events::add));

    private final SyncPlan plan = SyncPlan.of(List.of(
            new CopyFile(RelativePath.of("ok.txt"), Side.A, new FileMetadata(T1, 2)),
            new CopyFile(RelativePath.of("ko.txt"), Side.A, new FileMetadata(T1, 2)),
            new CreateDirectory(RelativePath.of("d"), Side.B),
            new Conflict(RelativePath.of("c.txt"), Conflict.Reason.CHANGED_ON_BOTH_SIDES,
                    Optional.of(new FileEntry(RelativePath.of("c.txt"), new FileMetadata(T2, 6))),
                    Optional.of(new FileEntry(RelativePath.of("c.txt"), new FileMetadata(T1, 6))))));

    @Test
    @DisplayName("un échec n'arrête pas les actions suivantes ; le registre ne retient que les réussites")
    void failuresAreIsolated() {
        PlanExecutor.Execution execution = executor.execute(plan, new Replicas(a, b), Registry.empty(),
                conflict -> conflict.keep(Side.A), NOW);

        assertEquals(4, execution.results().size());
        assertEquals(1, execution.results().stream().filter(ActionResult.Failure.class::isInstance).count());
        assertEquals(Optional.of("ok"), b.content("ok.txt"));
        assertTrue(b.isDirectory("d"));
        assertEquals(Optional.of("c de A"), b.content("c.txt"));
        Registry registry = execution.registry();
        assertEquals(Optional.of(RegistryEntry.file(RelativePath.of("ok.txt"), T1, T1)),
                registry.entry(RelativePath.of("ok.txt")));
        assertTrue(registry.entry(RelativePath.of("ko.txt")).isEmpty());
        assertEquals(Optional.of(NOW), registry.lastSync());
    }

    @Test
    @DisplayName("après un échec, le registre garde l'entrée du dernier sync : le prochain refera la même action")
    void failureKeepsThePreviousEntry() {
        RegistryEntry previous = RegistryEntry.file(RelativePath.of("ko.txt"), T1.minusSeconds(60), T1.minusSeconds(60));
        Registry registry = Registry.empty().apply(new RegistryChange.Put(previous));

        PlanExecutor.Execution execution = executor.execute(plan, new Replicas(a, b), registry,
                conflict -> Optional.empty(), NOW);

        assertEquals(Optional.of(previous), execution.registry().entry(RelativePath.of("ko.txt")));
    }

    @Test
    @DisplayName("la stratégie répond à tous les conflits avant la première action")
    void conflictsAreResolvedFirst() {
        List<Boolean> copiedBeforeQuestion = new ArrayList<>();

        executor.execute(plan, new Replicas(a, b), Registry.empty(), conflict -> {
            copiedBeforeQuestion.add(b.exists("ok.txt"));
            return Optional.empty();
        }, NOW);

        assertEquals(List.of(false), copiedBeforeQuestion);
    }

    @Test
    @DisplayName("les écouteurs reçoivent le plan résolu puis un résultat par action, dans l'ordre du plan")
    void listenersFollowThePlan() {
        PlanExecutor.Execution execution = executor.execute(plan, new Replicas(a, b), Registry.empty(),
                conflict -> Optional.empty(), NOW);

        assertEquals(new SyncEvent.PlanReady(execution.plan()), events.get(0));
        for (int i = 0; i < execution.results().size(); i++) {
            ActionResult result = assertInstanceOf(SyncEvent.ActionDone.class, events.get(i + 1)).result();
            assertEquals(execution.plan().actions().get(i), result.action());
        }
        assertInstanceOf(ActionResult.Skipped.class, execution.results().get(execution.results().size() - 1));
        assertEquals(Optional.of("c de B"), b.content("c.txt"), "conflit non résolu : rien n'est écrit");
    }
}
