package fr.univrouen.filesync.adapters.cli;

import fr.univrouen.filesync.adapters.view.StatusView;
import fr.univrouen.filesync.application.SyncFacade;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.PrintStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Sous-commande {@code syncstat} : affiche le profil et son registre, dans le
 * format choisi par {@code --format}.
 */
public final class StatusController implements Controller {

    /** Nom de la sous-commande. */
    public static final String NAME = "syncstat";

    /** Format par défaut. */
    public static final String DEFAULT_FORMAT = "text";

    /** Ligne d'usage, rappelée après une erreur. */
    public static final String USAGE = "Usage : syncstat [--format text|json] <nom>";

    /** Aide complète. */
    public static final String HELP = USAGE + "\n"
            + "Affiche le profil <nom> : ses deux côtés, ses réglages, son dernier sync et son registre.\n"
            + "  --format text|json     texte à lire (par défaut) ou JSON pour un script\n"
            + "Codes retour : 0 affiché, 1 profil inconnu ou saisie invalide, 2 fichier du profil illisible";

    private static final String FORMAT = "--format";

    private final SyncFacade facade;
    private final Map<String, StatusView> views;
    private final PrintStream err;

    /**
     * Crée le contrôleur de {@code syncstat}.
     *
     * @param facade la façade
     * @param views  une vue par format, dont {@value #DEFAULT_FORMAT}
     * @param err    la sortie des erreurs
     */
    public StatusController(SyncFacade facade, Map<String, StatusView> views, PrintStream err) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.views = Map.copyOf(views);
        this.err = Objects.requireNonNull(err, "err");
        if (!this.views.containsKey(DEFAULT_FORMAT)) {
            throw new IllegalArgumentException("Vue « " + DEFAULT_FORMAT + " » manquante");
        }
    }

    @Override
    public ExitCode run(List<String> arguments) {
        return Errors.report(() -> {
            CommandLine line = CommandLine.parse(arguments, Set.of(), Set.of(FORMAT));
            String name = line.positionals("nom de profil").getFirst();
            String format = line.single(FORMAT).orElse(DEFAULT_FORMAT);
            StatusView view = views.get(format);
            if (view == null) {
                throw new UsageException("Format inconnu : « " + RelativePath.printable(format) + " » (attendu : "
                        + String.join(", ", new TreeSet<>(views.keySet())) + ")");
            }
            view.render(facade.status(name));
            return ExitCode.OK;
        }, err, USAGE, NAME);
    }
}
