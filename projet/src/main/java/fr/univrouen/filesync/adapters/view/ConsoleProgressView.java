package fr.univrouen.filesync.adapters.view;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncListener;
import fr.univrouen.filesync.application.event.SyncSummary;
import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.ForgetEntry;
import fr.univrouen.filesync.domain.action.KeepBothVersions;
import fr.univrouen.filesync.domain.action.RecordEntry;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.Statistics;

import java.io.PrintStream;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Progression d'un sync dans le terminal : une ligne par copie et par
 * suppression, avec ses côtés source et cible, chaque échec avec sa cause, puis le bilan.
 * L'affichage détaillé ({@code --verbose}) ajoute le contenu de chaque côté au départ, la taille du
 * plan, chaque opération sur un côté et chaque fichier dont la date n'a pas été gardée.
 *
 * <p>Une opération recommencée après un échec passager est toujours signalée : la pause qui
 * précède la tentative suivante ne doit pas passer pour un blocage.</p>
 */
public final class ConsoleProgressView implements SyncListener {

    private final PrintStream out;
    private final boolean verbose;

    private ConsoleProgressView(PrintStream out, boolean verbose) {
        this.out = Objects.requireNonNull(out, "out");
        this.verbose = verbose;
    }

    /**
     * Crée l'affichage normal : une ligne par action, puis le bilan.
     *
     * @param out la sortie
     * @return l'affichage ordinaire : une ligne par fichier touché, puis le bilan
     */
    public static ConsoleProgressView normal(PrintStream out) {
        return new ConsoleProgressView(out, false);
    }

    /**
     * Crée l'affichage détaillé de {@code --verbose}.
     *
     * @param out la sortie
     * @return l'affichage détaillé de {@code --verbose}
     */
    public static ConsoleProgressView verbose(PrintStream out) {
        return new ConsoleProgressView(out, true);
    }

    @Override
    public void on(SyncEvent event) {
        switch (event) {
            case SyncEvent.Started started -> {
                out.println("Synchronisation du profil " + started.profile()
                        + (started.dryRun() ? " (simulation : rien ne sera modifié)" : ""));
                out.println(side("A", started.sideA(), started.contentA()));
                out.println(side("B", started.sideB(), started.contentB()));
            }
            case SyncEvent.PlanReady ready -> {
                if (verbose) {
                    long conflicts = ready.plan().actions().stream().filter(Conflict.class::isInstance).count();
                    out.println("Plan : " + count(ready.plan().size(), "action", "actions")
                            + (conflicts > 0 ? ", dont " + count(conflicts, "conflit", "conflits") + " sans réponse" : ""));
                }
            }
            case SyncEvent.ActionDone done -> show(done.result());
            case SyncEvent.StoreAccess access -> {
                if (verbose) {
                    out.println("  · " + access.side() + " : " + operation(access.operation(), access.path()));
                }
            }
            case SyncEvent.Retrying retrying -> out.println("  ↻ " + retrying.side() + " : "
                    + operation(retrying.operation(), retrying.path()) + " : tentative " + retrying.attempt()
                    + " sur " + retrying.maxAttempts() + " dans " + seconds(retrying.pause())
                    + " (" + retrying.reason() + ")");
            case SyncEvent.DateNotKept notKept -> {
                if (verbose) {
                    out.println("  · " + notKept.side() + " : date de " + notKept.path() + " non conservée ("
                            + "demandée " + notKept.requested().truncatedTo(ChronoUnit.SECONDS) + ", obtenue "
                            + notKept.obtained().truncatedTo(ChronoUnit.SECONDS) + ")");
                }
            }
            case SyncEvent.Finished finished -> summarize(finished.summary());
        }
        out.flush();
    }

    private String side(String name, SideLocation location, Statistics content) {
        String line = "  " + name + " : " + location;
        return verbose
                ? line + " (" + count(content.files(), "fichier", "fichiers") + ", "
                        + count(content.directories(), "dossier", "dossiers") + ", "
                        + count(content.bytes(), "octet", "octets") + ")"
                : line;
    }

    private static String operation(SyncEvent.StoreAccess.Operation operation, RelativePath path) {
        return switch (operation) {
            case OPEN -> "ouverture";
            case SCAN -> "parcours";
            case READ -> "lecture de " + path;
            case WRITE -> "écriture de " + path;
            case DELETE -> "suppression de " + path;
            case CREATE_DIRECTORY -> "création du dossier " + path + "/";
        };
    }

    private static String seconds(Duration pause) {
        long millis = pause.toMillis();
        return millis % 1000 == 0 ? millis / 1000 + " s" : millis + " ms";
    }

    private void show(ActionResult result) {
        switch (result) {
            case ActionResult.Success success -> describe(success.action()).ifPresent(out::println);
            case ActionResult.Failure failure -> out.println("ÉCHEC " + action(failure.action()) + " : " + failure.reason());
            case ActionResult.Skipped skipped -> out.println(skipped.action() instanceof Conflict conflict
                    ? "conflit non résolu : " + conflict.path() + " (" + conflict.reason().description() + ")"
                    : "ignoré : " + skipped.action().path() + " (" + skipped.reason() + ")");
        }
    }

    /** @return la ligne d'une action réussie, vide pour une action sans effet sur les fichiers */
    private static Optional<String> describe(SyncAction action) {
        return switch (action) {
            case RecordEntry _ -> Optional.empty();
            case ForgetEntry _ -> Optional.empty();
            default -> Optional.of(action(action));
        };
    }

    private static String action(SyncAction action) {
        return switch (action) {
            case CopyFile copy -> "copie de " + copy.source() + " vers " + copy.target() + " : " + copy.path();
            case DeleteFile delete -> "suppression dans " + delete.side() + " : " + delete.path();
            case CreateDirectory create -> "dossier créé dans " + create.side() + " : " + create.path() + "/";
            case DeleteDirectory delete -> "dossier supprimé dans " + delete.side() + " : " + delete.path() + "/";
            case KeepBothVersions both -> "deux versions gardées : " + both.path() + " (version de " + both.kept()
                    + ") et " + both.copyPath() + " (version de " + both.setAside() + "), des deux côtés";
            case RecordEntry entry -> "enregistrement de " + entry.path();
            case ForgetEntry forget -> "oubli de " + forget.path();
            case Conflict conflict -> "conflit sur " + conflict.path();
        };
    }

    private void summarize(SyncSummary summary) {
        out.println();
        if (summary.changes() == 0 && summary.failures().isEmpty() && summary.unresolved().isEmpty()) {
            out.println("Rien à faire : les deux côtés sont déjà synchronisés.");
            return;
        }
        List<String> parts = new ArrayList<>();
        addIfAny(parts, summary.copied(), "copie", "copies");
        addIfAny(parts, summary.deleted(), "suppression", "suppressions");
        addIfAny(parts, summary.directoriesCreated(), "dossier créé", "dossiers créés");
        addIfAny(parts, summary.directoriesDeleted(), "dossier supprimé", "dossiers supprimés");
        addIfAny(parts, summary.bothVersionsKept(), "conflit résolu en gardant les deux versions",
                "conflits résolus en gardant les deux versions");
        String done = parts.isEmpty() ? "aucune modification" : String.join(", ", parts);
        out.println((summary.dryRun() ? "Bilan de la simulation, rien n'a été modifié : " : "Bilan : ") + done
                + " ; " + count(summary.unresolved().size(), "conflit non résolu", "conflits non résolus")
                + ", " + count(summary.failures().size(), "échec", "échecs") + ".");
        if (summary.datesNotKept() > 0) {
            out.println(count(summary.datesNotKept(), "fichier écrit n'a pas gardé sa date d'origine",
                    "fichiers écrits n'ont pas gardé leur date d'origine") + " : le serveur date lui-même ce "
                    + "qu'il reçoit. Le registre garde la date de chaque côté, la prochaine synchronisation "
                    + "n'en est pas perturbée.");
        }
        if (!summary.unresolved().isEmpty() && !summary.dryRun()) {
            out.println("Les conflits non résolus restent en place : relancez sync pour y répondre, ou choisissez "
                    + "une règle avec --on-conflict=newest, keep-both, prefer-a ou prefer-b.");
        }
    }

    private static void addIfAny(List<String> parts, int number, String singular, String plural) {
        if (number > 0) {
            parts.add(count(number, singular, plural));
        }
    }

    private static String count(long number, String singular, String plural) {
        return number + " " + (number > 1 ? plural : singular);
    }
}
