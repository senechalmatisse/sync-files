package fr.univrouen.filesync.adapters.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;

/**
 * Traduction commune des erreurs prévues en message et en code retour : l'erreur est écrite une
 * fois, sans pile d'appels, avec sa cause. Une erreur imprévue n'est pas traitée ici : le routeur la signale.
 */
final class Errors {

    private Errors() {
    }

    /**
     * Opération d'un contrôleur, qui peut lever les erreurs prévues.
     */
    @FunctionalInterface
    interface Command {

        /**
         * @return le code retour de l'opération
         * @throws IOException si un fichier ne peut pas être lu ou écrit
         */
        ExitCode run() throws IOException;
    }

    /**
     * @param command l'opération
     * @param err     la sortie des erreurs
     * @param usage   la ligne d'usage, rappelée après une erreur d'usage
     * @param name    le nom de la sous-commande, pour l'aide
     * @return le code retour de l'opération, ou celui de son erreur
     */
    static ExitCode report(Command command, PrintStream err, String usage, String name) {
        try {
            return command.run();
        } catch (UsageException e) {
            err.println("Erreur : " + message(e));
            err.println(usage);
            err.println("Aide : " + name + " --help");
            return ExitCode.INVALID_INPUT;
        } catch (IllegalArgumentException e) {
            err.println("Erreur : " + message(e));
            return ExitCode.INVALID_INPUT;
        } catch (IllegalStateException | IOException | UncheckedIOException e) {
            err.println("Erreur : " + message(e));
            return ExitCode.FAILURE;
        } finally {
            err.flush();
        }
    }

    private static String message(Exception error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }
}
