package fr.univrouen.filesync.adapters.cli;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Routeur de la ligne de commande (MVC-R) : lit les options communes, choisit la sous-commande,
 * fait fabriquer son contrôleur pour ces options, puis traite ce que les contrôleurs ne traitent
 * pas : l'aide et les erreurs imprévues.
 *
 * <p>Options communes, reconnues avant ou après la sous-commande, jusqu'à {@code --} :
 * {@code -h}/{@code --help}, {@code -q}/{@code --quiet} et {@code -v}/{@code --verbose}.</p>
 */
public final class CliRouter {

    /** Nom du programme qui regroupe les sous-commandes. */
    public static final String PROGRAM = "filesync";

    /** Options communes, rappelées par chaque aide. */
    public static final String COMMON_OPTIONS = "Options communes :\n"
            + "  -h, --help             affiche cette aide\n"
            + "  -q, --quiet            n'affiche que les erreurs et les questions de conflit\n"
            + "  -v, --verbose          détaille chaque opération ; pile d'appels d'une erreur imprévue";

    private final Map<String, Route> routes = new LinkedHashMap<>();
    private final PrintStream out;
    private final PrintStream err;

    /**
     * Crée le routeur des sous-commandes.
     *
     * @param routes les sous-commandes, dans l'ordre de l'aide
     * @param out    la sortie, pour l'aide demandée
     * @param err    la sortie des erreurs
     */
    public CliRouter(List<Route> routes, PrintStream out, PrintStream err) {
        for (Route route : routes) {
            if (this.routes.putIfAbsent(route.name(), route) != null) {
                throw new IllegalArgumentException("Sous-commande en double : " + route.name());
            }
        }
        this.out = Objects.requireNonNull(out, "out");
        this.err = Objects.requireNonNull(err, "err");
    }

    /**
     * Programme {@code filesync <commande> [options]} : la sous-commande est le premier argument
     * qui n'est pas une option commune.
     *
     * @param arguments les arguments du programme
     * @return le code retour
     */
    public ExitCode route(List<String> arguments) {
        Common common = Common.extract(arguments);
        if (common.remaining().isEmpty() || common.remaining().getFirst().equals("--")) {
            if (common.help()) {
                out.println(generalHelp());
                out.flush();
                return ExitCode.OK;
            }
            return refuse("sous-commande manquante");
        }
        String command = common.remaining().getFirst();
        if (command.startsWith("-")) {
            return refuse("option inconnue avant la sous-commande : " + RelativePath.printable(command));
        }
        return dispatch(command, common.remaining().subList(1, common.remaining().size()), common);
    }

    /**
     * Programme dédié à une sous-commande : {@code new-profile}, {@code sync} ou {@code syncstat}.
     *
     * @param command   la sous-commande
     * @param arguments les arguments du programme
     * @return le code retour
     */
    public ExitCode route(String command, List<String> arguments) {
        Common common = Common.extract(arguments);
        return dispatch(command, common.remaining(), common);
    }

    private ExitCode dispatch(String command, List<String> arguments, Common common) {
        Route route = routes.get(command);
        if (route == null) {
            return refuse("sous-commande inconnue : " + RelativePath.printable(command));
        }
        if (common.help()) {
            out.println(route.help());
            out.println(COMMON_OPTIONS);
            out.flush();
            return ExitCode.OK;
        }
        GlobalOptions options;
        try {
            options = new GlobalOptions(common.quiet(), common.verbose());
        } catch (UsageException e) {
            err.println("Erreur : " + e.getMessage());
            err.flush();
            return ExitCode.INVALID_INPUT;
        }
        try {
            return route.controller().apply(options).run(arguments);
        } catch (RuntimeException e) {
            err.println("Erreur inattendue : " + e);
            if (options.verbose()) {
                e.printStackTrace(err);
            } else {
                err.println("Relancez avec --verbose pour le détail.");
            }
            return ExitCode.FAILURE;
        } finally {
            out.flush();
            err.flush();
        }
    }

    private ExitCode refuse(String problem) {
        err.println("Erreur : " + problem);
        err.println(generalUsage());
        err.flush();
        return ExitCode.INVALID_INPUT;
    }

    private String generalUsage() {
        return "Usage : " + PROGRAM + " <" + String.join("|", routes.keySet()) + "> [options]";
    }

    private String generalHelp() {
        StringBuilder help = new StringBuilder(generalUsage()).append("\nSous-commandes :");
        for (Route route : routes.values()) {
            help.append("\n  ").append(String.format("%-21s", route.name())).append("  ").append(route.summary());
        }
        return help.append("\nAide d'une sous-commande : ").append(PROGRAM).append(" <sous-commande> --help\n")
                .append(COMMON_OPTIONS).toString();
    }

    /** Options communes reconnues, et le reste des arguments dans l'ordre. */
    private record Common(boolean help, boolean quiet, boolean verbose, List<String> remaining) {

        static Common extract(List<String> arguments) {
            boolean help = false;
            boolean quiet = false;
            boolean verbose = false;
            List<String> remaining = new ArrayList<>();
            boolean optionsEnded = false;
            for (String argument : arguments) {
                if (optionsEnded) {
                    remaining.add(argument);
                    continue;
                }
                switch (argument) {
                    case "-h", "--help" -> help = true;
                    case "-q", "--quiet" -> quiet = true;
                    case "-v", "--verbose" -> verbose = true;
                    case "--" -> {
                        optionsEnded = true;
                        remaining.add(argument);
                    }
                    default -> remaining.add(argument);
                }
            }
            return new Common(help, quiet, verbose, List.copyOf(remaining));
        }
    }
}
