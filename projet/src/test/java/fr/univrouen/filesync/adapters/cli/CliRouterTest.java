package fr.univrouen.filesync.adapters.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.testsupport.Console;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Routeur : options communes, choix de la sous-commande, aide et erreurs imprévues.
 */
@DisplayName("Routeur de la ligne de commande")
class CliRouterTest {

    private final Console out = new Console();
    private final Console err = new Console();
    private final List<String> calls = new ArrayList<>();
    private final CliRouter router = new CliRouter(List.of(
            route("alpha", ExitCode.OK),
            route("beta", ExitCode.UNRESOLVED_CONFLICTS),
            new Route("panne", "lève une erreur imprévue", "Usage : panne", _ -> _ -> {
                throw new NullPointerException("défaut du programme");
            })), out.stream(), err.stream());

    @Test
    @DisplayName("la sous-commande reçoit ses arguments, sans les options communes, et les options lues")
    void dispatchesWithoutCommonOptions() {
        assertEquals(ExitCode.OK, router.route(List.of("-q", "alpha", "x", "--quiet", "--option", "y")));
        assertEquals(ExitCode.UNRESOLVED_CONFLICTS, router.route("beta", List.of("--verbose", "z")));

        assertEquals(List.of("alpha quiet=true verbose=false [x, --option, y]",
                "beta quiet=false verbose=true [z]"), calls);
    }

    @Test
    @DisplayName("après « -- », plus aucune option commune : tout va à la sous-commande")
    void doubleDashStopsCommonOptions() {
        router.route("alpha", List.of("x", "--", "-q", "--help"));

        assertEquals(List.of("alpha quiet=false verbose=false [x, --, -q, --help]"), calls);
    }

    @Test
    @DisplayName("--help : l'aide de la sous-commande et les options communes, code 0, rien n'est lancé")
    void helpOfACommand() {
        assertEquals(ExitCode.OK, router.route("beta", List.of("p", "-h")));

        assertEquals("Usage : beta\n" + CliRouter.COMMON_OPTIONS + "\n", out.text());
        assertTrue(calls.isEmpty());
    }

    @Test
    @DisplayName("filesync --help : la liste des sous-commandes")
    void generalHelp() {
        assertEquals(ExitCode.OK, router.route(List.of("--help")));

        assertTrue(out.text().startsWith("""
                Usage : filesync <alpha|beta|panne> [options]
                Sous-commandes :
                  alpha                  commande alpha
                  beta                   commande beta
                  panne                  lève une erreur imprévue
                Aide d'une sous-commande : filesync <sous-commande> --help
                """), out.text());
    }

    @Test
    @DisplayName("sous-commande absente ou inconnue, option commune en double emploi : code 1")
    void refusals() {
        assertEquals(ExitCode.INVALID_INPUT, router.route(List.of()));
        assertEquals(ExitCode.INVALID_INPUT, router.route(List.of("gamma")));
        assertEquals(ExitCode.INVALID_INPUT, router.route(List.of("--vite", "alpha")));
        assertEquals(ExitCode.INVALID_INPUT, router.route("alpha", List.of("-q", "-v")));

        List<String> errors = err.text().lines().filter(line -> line.startsWith("Erreur")).toList();
        assertEquals(List.of("Erreur : sous-commande manquante", "Erreur : sous-commande inconnue : gamma",
                "Erreur : option inconnue avant la sous-commande : --vite",
                "Erreur : --quiet et --verbose s'excluent"), errors);
        assertTrue(calls.isEmpty());
    }

    @Test
    @DisplayName("erreur imprévue : code 2, sans pile d'appels sauf avec --verbose")
    void unexpectedErrors() {
        assertEquals(ExitCode.FAILURE, router.route("panne", List.of()));
        assertEquals("""
                Erreur inattendue : java.lang.NullPointerException: défaut du programme
                Relancez avec --verbose pour le détail.
                """, err.text());

        assertEquals(ExitCode.FAILURE, router.route("panne", List.of("--verbose")));
        assertTrue(err.text().contains("\tat fr.univrouen.filesync.adapters.cli.CliRouterTest"), err.text());
    }

    @Test
    @DisplayName("deux sous-commandes du même nom sont refusées")
    void duplicateRoutes() {
        try {
            new CliRouter(List.of(route("alpha", ExitCode.OK), route("alpha", ExitCode.OK)), out.stream(),
                    err.stream());
        } catch (IllegalArgumentException e) {
            assertEquals("Sous-commande en double : alpha", e.getMessage());
            return;
        }
        throw new AssertionError("doublon accepté");
    }

    private Route route(String name, ExitCode code) {
        return new Route(name, "commande " + name, "Usage : " + name, options -> arguments -> {
            calls.add(name + " quiet=" + options.quiet() + " verbose=" + options.verbose() + " " + arguments);
            return code;
        });
    }
}
