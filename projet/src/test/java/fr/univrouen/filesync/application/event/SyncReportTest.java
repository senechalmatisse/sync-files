package fr.univrouen.filesync.application.event;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.ForgetEntry;
import fr.univrouen.filesync.domain.action.KeepBothVersions;
import fr.univrouen.filesync.domain.action.RecordEntry;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.FileEntry;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bilan d'un sync, compté au fil des actions.
 */
@DisplayName("Bilan d'un sync")
class SyncReportTest {

    private static final Instant T = Instant.parse("2026-01-01T10:00:00Z");
    private static final RelativePath F = RelativePath.of("f.txt");
    private static final FileMetadata M = new FileMetadata(T, 1);
    private static final RegistryChange CHANGE = new RegistryChange.Remove(F);
    private static final Conflict CONFLICT = new Conflict(F, Conflict.Reason.CHANGED_ON_BOTH_SIDES,
            Optional.of(new FileEntry(F, M)), Optional.of(new FileEntry(F, M)));

    @Test
    @DisplayName("chaque réussite est comptée selon son action ; registre seul : aucun changement")
    void countsEachKindOfAction() {
        SyncReport report = new SyncReport(false);
        List.of(new CopyFile(F, Side.A, M), new CopyFile(F, Side.B, M), new DeleteFile(F, Side.A),
                        new CreateDirectory(F, Side.B), new DeleteDirectory(F, Side.A),
                        new KeepBothVersions(F, Side.A, RelativePath.of("g.txt"), M, M),
                        new RecordEntry(RegistryEntry.file(F, T, T)), new ForgetEntry(F))
                .forEach(action -> report.on(new SyncEvent.ActionDone(new ActionResult.Success(action, CHANGE))));

        SyncSummary summary = report.summary();

        assertEquals(new SyncSummary(false, 2, 1, 1, 1, 1, 0, List.of(), List.of()), summary);
        assertEquals(6, summary.changes());
        assertEquals(SyncSummary.Outcome.SUCCESS, summary.outcome());
    }

    @Test
    @DisplayName("un échec l'emporte sur un conflit non résolu, qui l'emporte sur la réussite")
    void outcomePrecedence() {
        SyncReport report = new SyncReport(true);
        report.on(new SyncEvent.ActionDone(new ActionResult.Skipped(CONFLICT, "non résolu")));
        assertEquals(SyncSummary.Outcome.UNRESOLVED_CONFLICTS, report.summary().outcome());

        ActionResult.Failure failure = new ActionResult.Failure(new DeleteFile(F, Side.B), "disque plein");
        report.on(new SyncEvent.ActionDone(failure));

        SyncSummary summary = report.summary();
        assertEquals(SyncSummary.Outcome.FAILURES, summary.outcome());
        assertEquals(List.of(failure), summary.failures());
        assertEquals(List.of(CONFLICT), summary.unresolved());
        assertEquals(true, summary.dryRun());
    }

    @Test
    @DisplayName("chaque date non gardée est comptée, sans changer l'issue")
    void countsDatesNotKept() {
        SyncReport report = new SyncReport(false);
        report.on(new SyncEvent.DateNotKept(Side.B, F, T, T.plusSeconds(60)));
        report.on(new SyncEvent.DateNotKept(Side.B, RelativePath.of("g.txt"), T, T.plusSeconds(60)));

        SyncSummary summary = report.summary();

        assertEquals(2, summary.datesNotKept());
        assertEquals(SyncSummary.Outcome.SUCCESS, summary.outcome());
    }

    @Test
    @DisplayName("les autres événements ne changent pas le bilan")
    void ignoresOtherEvents() {
        SyncReport report = new SyncReport(false);
        report.on(new SyncEvent.Finished(new SyncSummary(false, 9, 9, 9, 9, 9, 9, List.of(), List.of())));
        report.on(new SyncEvent.Retrying(Side.A, SyncEvent.StoreAccess.Operation.SCAN, RelativePath.ROOT, 2, 3,
                Duration.ofSeconds(1), "coupure"));

        assertEquals(0, report.summary().changes());
        assertEquals(0, report.summary().datesNotKept());
    }
}
