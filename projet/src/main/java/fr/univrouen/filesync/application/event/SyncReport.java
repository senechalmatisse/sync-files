package fr.univrouen.filesync.application.event;

import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.KeepBothVersions;

import java.util.ArrayList;
import java.util.List;

/**
 * Écouteur qui tient le bilan d'un sync. Une instance par sync.
 */
public final class SyncReport implements SyncListener {

    private final boolean dryRun;
    private final List<ActionResult.Failure> failures = new ArrayList<>();
    private final List<Conflict> unresolved = new ArrayList<>();
    private int copied;
    private int deleted;
    private int directoriesCreated;
    private int directoriesDeleted;
    private int bothVersionsKept;
    private int datesNotKept;

    /**
     * Crée un bilan vide.
     *
     * @param dryRun {@code true} pour une simulation
     */
    public SyncReport(boolean dryRun) {
        this.dryRun = dryRun;
    }

    @Override
    public void on(SyncEvent event) {
        if (event instanceof SyncEvent.ActionDone(ActionResult result)) {
            count(result);
        } else if (event instanceof SyncEvent.DateNotKept) {
            datesNotKept++;
        }
    }

    private void count(ActionResult result) {
        switch (result) {
            case ActionResult.Success success -> {
                switch (success.action()) {
                    case CopyFile _ -> copied++;
                    case DeleteFile _ -> deleted++;
                    case CreateDirectory _ -> directoriesCreated++;
                    case DeleteDirectory _ -> directoriesDeleted++;
                    case KeepBothVersions _ -> bothVersionsKept++;
                    default -> {
                        // enregistrer ou oublier une entrée ne change aucun fichier
                    }
                }
            }
            case ActionResult.Failure failure -> failures.add(failure);
            case ActionResult.Skipped skipped -> {
                if (skipped.action() instanceof Conflict conflict) {
                    unresolved.add(conflict);
                }
            }
        }
    }

    /**
     * Rend le bilan à cet instant.
     *
     * @return le bilan à cet instant
     */
    public SyncSummary summary() {
        return new SyncSummary(dryRun, copied, deleted, directoriesCreated, directoriesDeleted, bothVersionsKept,
                datesNotKept, failures, unresolved);
    }
}
