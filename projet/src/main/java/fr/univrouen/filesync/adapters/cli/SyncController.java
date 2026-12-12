package fr.univrouen.filesync.adapters.cli;

import fr.univrouen.filesync.application.SyncFacade;
import fr.univrouen.filesync.application.event.SyncSummary;
import fr.univrouen.filesync.application.usecase.SyncOptions;

import java.io.PrintStream;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Sous-commande {@code sync}. La progression est affichée par la vue branchée
 * sur la façade ; ce contrôleur lit les options et rend le code retour d'après le bilan.
 */
public final class SyncController implements Controller {

    /** Nom de la sous-commande. */
    public static final String NAME = "sync";

    /** Ligne d'usage, rappelée après une erreur. */
    public static final String USAGE = "Usage : sync [--dry-run] [--backup] [--force] [--on-conflict <règle>] <nom>";

    /** Aide complète. */
    public static final String HELP = USAGE + "\n"
            + "Synchronise les deux côtés du profil <nom>, d'après son registre.\n"
            + "  --dry-run              affiche le plan sans rien modifier ; aucune question n'est posée\n"
            + "  --backup               garde chaque version remplacée ou supprimée dans .filesync-backup/\n"
            + "  --force                passe outre le garde-fou : un côté vide alors que le registre ne l'est pas\n"
            + "  --on-conflict <règle>  pour ce sync : ask, newest, keep-both, prefer-a, prefer-b ou skip\n"
            + "Codes retour : 0 synchronisé, 1 saisie invalide, 2 échec, 3 conflits non résolus";

    private static final String DRY_RUN = "--dry-run";
    private static final String BACKUP = "--backup";
    private static final String FORCE = "--force";
    private static final String ON_CONFLICT = "--on-conflict";

    private final SyncFacade facade;
    private final PrintStream err;

    /**
     * Crée le contrôleur de {@code sync}.
     *
     * @param facade la façade, dont l'écouteur affiche la progression
     * @param err    la sortie des erreurs
     */
    public SyncController(SyncFacade facade, PrintStream err) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.err = Objects.requireNonNull(err, "err");
    }

    @Override
    public ExitCode run(List<String> arguments) {
        return Errors.report(() -> {
            CommandLine line = CommandLine.parse(arguments, Set.of(DRY_RUN, BACKUP, FORCE), Set.of(ON_CONFLICT));
            String name = line.positionals("nom de profil").get(0);
            SyncOptions options = new SyncOptions(line.has(DRY_RUN), line.has(BACKUP), line.has(FORCE),
                    line.conflictPolicy(ON_CONFLICT));
            return exitCode(facade.synchronize(name, options));
        }, err, USAGE, NAME);
    }

    private static ExitCode exitCode(SyncSummary summary) {
        return switch (summary.outcome()) {
            case SUCCESS -> ExitCode.OK;
            case FAILURES -> ExitCode.FAILURE;
            case UNRESOLVED_CONFLICTS -> ExitCode.UNRESOLVED_CONFLICTS;
        };
    }
}
