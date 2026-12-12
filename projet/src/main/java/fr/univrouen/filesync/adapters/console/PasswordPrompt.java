package fr.univrouen.filesync.adapters.console;

import java.io.Console;
import java.lang.reflect.Method;
import java.net.PasswordAuthentication;
import java.util.Objects;
import java.util.Optional;

/**
 * Invite d'identifiants dans le terminal : l'identifiant s'affiche à la saisie, le mot de passe
 * non. Sans terminal interactif (sortie redirigée, script, test), l'invite ne demande rien : un
 * programme lancé par cron ne reste jamais bloqué sur une question.
 */
public final class PasswordPrompt {

    /** Aucune invite. */
    public static final PasswordPrompt NONE = new PasswordPrompt(null);

    private final Terminal terminal;

    /** Lecture dans le terminal, remplaçable dans les tests. */
    public interface Terminal {

        /**
         * Lit une ligne saisie.
         *
         * @param prompt le texte affiché avant la saisie
         * @return la ligne saisie, ou {@code null} en fin d'entrée
         */
        String readLine(String prompt);

        /**
         * Lit un mot de passe sans l'afficher.
         *
         * @param prompt le texte affiché avant la saisie
         * @return le mot de passe saisi sans écho, ou {@code null} en fin d'entrée
         */
        char[] readPassword(String prompt);
    }

    /**
     * Crée une invite dans un terminal donné.
     *
     * @param terminal le terminal, ou {@code null} pour ne rien demander
     */
    public PasswordPrompt(Terminal terminal) {
        this.terminal = terminal;
    }

    /**
     * Crée l'invite adaptée à la console du programme.
     *
     * @param console la console du programme, ou {@code null}
     * @return une invite dans cette console si elle est interactive, {@link #NONE} sinon
     */
    public static PasswordPrompt of(Console console) {
        if (console == null || !interactive(console)) {
            return NONE;
        }
        return new PasswordPrompt(new Terminal() {
            @Override
            public String readLine(String prompt) {
                return console.readLine("%s", prompt);
            }

            @Override
            public char[] readPassword(String prompt) {
                return console.readPassword("%s", prompt);
            }
        });
    }

    /**
     * Demande l'identifiant puis le mot de passe.
     *
     * @param location le serveur qui les demande, affiché dans la question
     * @return les identifiants, ou rien si l'invite est désactivée ou que l'identifiant est vide
     */
    public Optional<PasswordAuthentication> ask(String location) {
        Objects.requireNonNull(location, "location");
        if (terminal == null) {
            return Optional.empty();
        }
        String user = terminal.readLine("Identifiant pour " + location + " : ");
        if (user == null || user.isBlank()) {
            return Optional.empty();
        }
        char[] password = terminal.readPassword("Mot de passe de " + user.strip() + " : ");
        if (password == null) {
            return Optional.empty();
        }
        return Optional.of(new PasswordAuthentication(user.strip(), password));
    }

    /**
     * Depuis Java 22, {@link System#console()} rend une console même quand les flux sont redirigés :
     * {@code Console.isTerminal()} dit alors si elle est interactive. Java 21 n'a pas cette méthode,
     * mais n'y rend une console que pour un terminal.
     */
    private static boolean interactive(Console console) {
        try {
            Method isTerminal = Console.class.getMethod("isTerminal");
            return Boolean.TRUE.equals(isTerminal.invoke(console));
        } catch (NoSuchMethodException e) {
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
