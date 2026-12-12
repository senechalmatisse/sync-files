package fr.univrouen.filesync.adapters.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.profile.ConflictPolicy;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Lecture des arguments d'une sous-commande.
 */
@DisplayName("Arguments d'une sous-commande")
class CommandLineTest {

    private static final Set<String> FLAGS = Set.of("--force", "--dry-run");
    private static final Set<String> VALUED = Set.of("--exclude", "--on-conflict");

    @Test
    @DisplayName("options sans valeur, à valeur (« --nom valeur » ou « --nom=valeur »), et positionnels")
    void readsEveryKind() {
        CommandLine line = parse("--force", "p", "--exclude", "*.tmp", "A", "--exclude=b=c", "-", "B");

        assertTrue(line.has("--force"));
        assertFalse(line.has("--dry-run"));
        assertEquals(List.of("*.tmp", "b=c"), line.all("--exclude"));
        assertEquals(List.of(), line.all("--on-conflict"));
        assertEquals(Optional.empty(), line.single("--on-conflict"));
        assertEquals(List.of("p", "A", "-", "B"), line.positionals("nom", "a", "tiret", "b"));
    }

    @Test
    @DisplayName("la valeur suit l'option même si elle commence par un tiret ; « -- » termine les options")
    void valuesAndDoubleDash() {
        CommandLine line = parse("--exclude", "-x", "--", "--force", "-p");

        assertEquals(List.of("-x"), line.all("--exclude"));
        assertFalse(line.has("--force"));
        assertEquals(List.of("--force", "-p"), line.positionals("premier", "second"));
    }

    @Test
    @DisplayName("une règle de conflit se lit par son code")
    void conflictPolicy() {
        assertEquals(Optional.of(ConflictPolicy.KEEP_BOTH), parse("--on-conflict=keep-both").conflictPolicy("--on-conflict"));
        assertEquals(Optional.empty(), parse().conflictPolicy("--on-conflict"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("misuses")
    @DisplayName("usage incorrect : message précis")
    void misuses(String label, List<String> arguments, String message) {
        UsageException refused = assertThrows(UsageException.class, () -> {
            CommandLine line = CommandLine.parse(arguments, FLAGS, VALUED);
            line.single("--on-conflict");
            line.conflictPolicy("--on-conflict");
            line.positionals("nom de profil");
        });

        assertEquals(message, refused.getMessage());
    }

    static List<Arguments> misuses() {
        return List.of(
                Arguments.of("option inconnue", List.of("--vite"), "Option inconnue : --vite"),
                Arguments.of("caractère de contrôle", List.of("--\u001b[2J"), "Option inconnue : --" + "\\" + "u001B[2J"),
                Arguments.of("valeur manquante", List.of("p", "--exclude"), "L'option --exclude attend une valeur"),
                Arguments.of("valeur en trop", List.of("--force=oui", "p"), "L'option --force ne prend pas de valeur"),
                Arguments.of("valeur unique donnée deux fois", List.of("--on-conflict=ask", "--on-conflict", "skip", "p"),
                        "L'option --on-conflict est donnée plusieurs fois"),
                Arguments.of("règle inconnue", List.of("--on-conflict=hasard", "p"),
                        "Politique de conflit inconnue : \"hasard\" (attendu : ask, newest, keep-both, prefer-a, "
                                + "prefer-b, skip)"),
                Arguments.of("positionnel manquant", List.of(), "Nom de profil manquant"),
                Arguments.of("positionnel en trop", List.of("p", "q"), "Argument inattendu : q"));
    }

    private static CommandLine parse(String... arguments) {
        return CommandLine.parse(List.of(arguments), FLAGS, VALUED);
    }
}
