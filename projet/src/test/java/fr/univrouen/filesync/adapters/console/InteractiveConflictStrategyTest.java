package fr.univrouen.filesync.adapters.console;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.testsupport.Console;

import java.io.Reader;
import java.io.StringReader;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Questions posées à l'utilisateur pour chaque conflit.
 */
@DisplayName("Conflits résolus en posant la question")
class InteractiveConflictStrategyTest {

    private static final RelativePath F = RelativePath.of("docs/f.txt");
    private static final Conflict CONFLICT = new Conflict(F, Conflict.Reason.CHANGED_ON_BOTH_SIDES,
            Optional.of(new FileEntry(F, new FileMetadata(Instant.parse("2026-01-02T10:00:00Z"), 6))),
            Optional.of(new FileEntry(F, new FileMetadata(Instant.parse("2026-01-03T11:30:00Z"), 1))));

    private final Console console = new Console();

    @ParameterizedTest(name = "« {0} » garde B")
    @ValueSource(strings = {"b", "B", "  b  "})
    @DisplayName("la réponse désigne le côté gardé, en majuscule ou non")
    void answerKeepsASide(String answer) {
        SyncAction action = strategy(answer + "\n").resolve(CONFLICT).orElseThrow();

        assertEquals(Side.B, assertInstanceOf(CopyFile.class, action).source());
        assertTrue(console.text().contains("Version de B gardée"), console.text());
    }

    @Test
    @DisplayName("la question montre les deux versions : date et taille")
    void showsBothVersions() {
        strategy("a\n").resolve(CONFLICT);

        String text = console.text();
        assertTrue(text.startsWith("Conflit sur docs/f.txt : modifié des deux côtés depuis le dernier sync\n"), text);
        assertTrue(text.contains("  A : fichier modifié le 2026-01-02 10:00:00, 6 octets\n"), text);
        assertTrue(text.contains("  B : fichier modifié le 2026-01-03 11:30:00, 1 octet\n"), text);
    }

    @Test
    @DisplayName("Entrée seule : le conflit est ignoré")
    void emptyAnswerSkips() {
        assertEquals(Optional.empty(), strategy("\n").resolve(CONFLICT));
        assertTrue(console.text().contains("Conflit ignoré : les deux versions restent en place."));
    }

    @Test
    @DisplayName("trois réponses non comprises : le conflit est ignoré ; un caractère de contrôle n'est pas réaffiché")
    void unclearAnswersSkip() {
        assertEquals(Optional.empty(), strategy("oui\n\u001b[2J\nc\nA\n").resolve(CONFLICT));

        String text = console.text();
        assertEquals(3, count(text, "Réponse non comprise"));
        assertTrue(text.contains("après 3 réponses non comprises"), text);
        assertFalse(text.contains("\u001b"), "séquence d'échappement réaffichée");
    }

    @Test
    @DisplayName("entrée fermée : ce conflit et les suivants sont ignorés sans nouvelle question")
    void closedInputSkipsEverything() {
        InteractiveConflictStrategy strategy = strategy("");

        assertEquals(Optional.empty(), strategy.resolve(CONFLICT));
        assertEquals(Optional.empty(), strategy.resolve(CONFLICT));

        assertEquals(1, count(console.text(), "Garder [A]"));
        assertEquals(2, count(console.text(), "entrée fermée"));
    }

    @Test
    @DisplayName("fichier contre dossier : aucune question, le conflit reste")
    void typeMismatchAsksNothing() {
        Conflict mismatch = new Conflict(F, Conflict.Reason.FILE_AND_DIRECTORY,
                Optional.of(new FileEntry(F, new FileMetadata(Instant.EPOCH, 0))),
                Optional.of(new DirectoryEntry(F, List.of())));

        assertEquals(Optional.empty(), strategy("a\n").resolve(mismatch));
        assertFalse(console.text().contains("Garder [A]"));
        assertTrue(console.text().contains("  B : dossier\n"));
    }

    private InteractiveConflictStrategy strategy(String input) {
        Reader answers = new StringReader(input);
        return new InteractiveConflictStrategy(answers, console.stream(), ZoneOffset.UTC);
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
            count++;
        }
        return count;
    }
}
