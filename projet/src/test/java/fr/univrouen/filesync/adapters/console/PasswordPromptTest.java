package fr.univrouen.filesync.adapters.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.PasswordAuthentication;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Invite d'identifiants : l'identifiant affiché, le mot de passe masqué, rien sans terminal.
 */
@DisplayName("Invite d'identifiants")
class PasswordPromptTest {

    private final List<String> prompts = new ArrayList<>();

    @Test
    @DisplayName("demande l'identifiant pour le serveur, puis le mot de passe de cet identifiant")
    void asksUserThenPassword() {
        PasswordPrompt prompt = new PasswordPrompt(terminal(" alice ", "s3cret".toCharArray()));

        PasswordAuthentication credentials = prompt.ask("https://cloud.example.org/").orElseThrow();

        assertEquals("alice", credentials.getUserName());
        assertEquals("s3cret", new String(credentials.getPassword()));
        assertEquals(List.of("Identifiant pour https://cloud.example.org/ : ", "Mot de passe de alice : "), prompts);
    }

    @Test
    @DisplayName("un identifiant vide ou une fin d'entrée abandonnent sans rien demander de plus")
    void emptyAnswersGiveNothing() {
        assertEquals(Optional.empty(), new PasswordPrompt(terminal("  ", null)).ask("https://h/"));
        assertEquals(Optional.empty(), new PasswordPrompt(terminal(null, null)).ask("https://h/"));
        assertEquals(Optional.empty(), new PasswordPrompt(terminal("alice", null)).ask("https://h/"));
        assertEquals(List.of("Identifiant pour https://h/ : ", "Identifiant pour https://h/ : ",
                "Identifiant pour https://h/ : ", "Mot de passe de alice : "), prompts);
    }

    @Test
    @DisplayName("sans terminal interactif, l'invite ne demande rien")
    void noTerminalNoQuestion() {
        assertSame(PasswordPrompt.NONE, PasswordPrompt.of(null));
        assertEquals(Optional.empty(), PasswordPrompt.NONE.ask("https://h/"));
        assertTrue(prompts.isEmpty());
    }

    private PasswordPrompt.Terminal terminal(String user, char[] password) {
        return new PasswordPrompt.Terminal() {
            @Override
            public String readLine(String prompt) {
                prompts.add(prompt);
                return user;
            }

            @Override
            public char[] readPassword(String prompt) {
                prompts.add(prompt);
                return password;
            }
        };
    }
}
