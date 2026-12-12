package fr.univrouen.filesync.domain.rule;

import static fr.univrouen.filesync.domain.change.FileStatus.ABSENT;
import static fr.univrouen.filesync.domain.change.FileStatus.CHANGED;
import static fr.univrouen.filesync.domain.change.FileStatus.UNCHANGED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.ForgetEntry;
import fr.univrouen.filesync.domain.action.KeepBothVersions;
import fr.univrouen.filesync.domain.action.RecordEntry;
import fr.univrouen.filesync.domain.change.FileStatus;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * La table de décision, ligne par ligne.
 */
@DisplayName("Table de décision du sujet")
class DecisionTableTest {

    private static final RelativePath PATH = RelativePath.of("docs/f.txt");
    private static final Instant RECORDED = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant DATE_A = Instant.parse("2026-02-01T10:00:00Z");
    private static final Instant DATE_B = Instant.parse("2026-03-01T10:00:00Z");

    static Stream<Arguments> lines() {
        return Stream.of(
                Arguments.of(1, CHANGED, ABSENT, "copie A -> B"),
                Arguments.of(2, ABSENT, CHANGED, "copie B -> A"),
                Arguments.of(3, UNCHANGED, UNCHANGED, "rien"),
                Arguments.of(4, CHANGED, UNCHANGED, "copie A -> B"),
                Arguments.of(5, UNCHANGED, CHANGED, "copie B -> A"),
                Arguments.of(6, CHANGED, CHANGED, "conflit"),
                Arguments.of(7, UNCHANGED, ABSENT, "suppression du fichier dans A"),
                Arguments.of(8, ABSENT, UNCHANGED, "suppression du fichier dans B"),
                Arguments.of(9, ABSENT, ABSENT, "oubli"));
    }

    @ParameterizedTest(name = "ligne {0} : {1} {2} -> {3}")
    @MethodSource("lines")
    @DisplayName("chaque ligne décide de son action, et elle seule s'applique")
    void eachLineDecidesItsAction(int line, FileStatus statusA, FileStatus statusB, String expected) {
        Situation situation = fileSituation(statusA, statusB, false);

        Decision decision = SyncRuleChain.standard().decide(situation).orElseThrow();

        assertEquals(expected, describe(decision), "action de la ligne " + line);
        assertEquals(List.of(line), applicableLines(situation), "lignes qui s'appliquent");
    }

    @Test
    @DisplayName("les neuf couples de symboles sont couverts, chacun par une seule ligne")
    void linesAreDisjointAndComplete() {
        for (FileStatus statusA : FileStatus.values()) {
            for (FileStatus statusB : FileStatus.values()) {
                Situation situation = fileSituation(statusA, statusB, false);
                assertEquals(1, applicableLines(situation).size(),
                        "lignes pour " + statusA.symbol() + " " + statusB.symbol());
            }
        }
    }

    @Test
    @DisplayName("ligne 6, dates égales : on enregistre sans copier")
    void sameDatesOnBothSidesAreRecorded() {
        Decision decision = DecisionTable.CHANGED_ON_BOTH_SIDES.decide(fileSituation(CHANGED, CHANGED, true))
                .orElseThrow();

        RecordEntry record = assertInstanceOf(RecordEntry.class, decision.actions().getFirst());
        assertEquals(RegistryEntry.file(PATH, DATE_A, DATE_B), record.entry());
    }

    @Test
    @DisplayName("ligne 6, dates différentes : conflit qui garde les deux versions")
    void differentDatesOnBothSidesAreAConflict() {
        Decision decision = DecisionTable.CHANGED_ON_BOTH_SIDES.decide(fileSituation(CHANGED, CHANGED, false))
                .orElseThrow();

        Conflict conflict = assertInstanceOf(Conflict.class, decision.actions().getFirst());
        assertEquals(Conflict.Reason.CHANGED_ON_BOTH_SIDES, conflict.reason());
        assertEquals(Optional.of(new CopyFile(PATH, Side.B, new FileMetadata(DATE_B, 1))), conflict.keep(Side.B));
    }

    @Test
    @DisplayName("modifié dans A, supprimé dans B : recopié dans B, jamais supprimé (BUG-03)")
    void modifiedAndDeletedIsCopiedBack() {
        Situation situation = new Situation(PATH, file(DATE_A), Optional.empty(),
                Optional.of(RegistryEntry.file(PATH, RECORDED, RECORDED)), CHANGED, ABSENT, false);

        Decision decision = SyncRuleChain.standard().decide(situation).orElseThrow();

        assertEquals(List.of(new CopyFile(PATH, Side.A, new FileMetadata(DATE_A, 1))), decision.actions());
    }

    @Test
    @DisplayName("un dossier suit la table sur sa seule présence")
    void directoriesFollowTheTable() {
        RelativePath dir = RelativePath.of("docs");
        Optional<FileNode> present = Optional.of(new DirectoryEntry(dir, List.of()));
        Optional<RegistryEntry> known = Optional.of(RegistryEntry.directory(dir));
        SyncRuleChain chain = SyncRuleChain.standard();

        assertEquals(List.of(new CreateDirectory(dir, Side.B)), chain.decide(
                new Situation(dir, present, Optional.empty(), Optional.empty(), CHANGED, ABSENT, false))
                .orElseThrow().actions());
        assertEquals(List.of(new DeleteDirectory(dir, Side.A)), chain.decide(
                new Situation(dir, present, Optional.empty(), known, UNCHANGED, ABSENT, false))
                .orElseThrow().actions());
        assertEquals(List.of(new RecordEntry(RegistryEntry.directory(dir))), chain.decide(
                new Situation(dir, present, present, Optional.empty(), CHANGED, CHANGED, true))
                .orElseThrow().actions());
        assertEquals(List.of(new ForgetEntry(dir)), chain.decide(
                new Situation(dir, Optional.empty(), Optional.empty(), known, ABSENT, ABSENT, false))
                .orElseThrow().actions());
    }

    @Test
    @DisplayName("fichier d'un côté, dossier de l'autre : conflit, quelle que soit la ligne")
    void fileFacingDirectoryIsAConflict() {
        Situation situation = new Situation(PATH, file(DATE_A), Optional.of(new DirectoryEntry(PATH, List.of())),
                Optional.empty(), CHANGED, CHANGED, true);

        Decision decision = SyncRuleChain.standard().decide(situation).orElseThrow();

        Conflict conflict = assertInstanceOf(Conflict.class, decision.actions().getFirst());
        assertEquals(Conflict.Reason.FILE_AND_DIRECTORY, conflict.reason());
        assertEquals(Optional.empty(), conflict.keep(Side.A), "aucune copie ne résout ce conflit");
    }

    @Test
    @DisplayName("la chaîne rend la décision de la première règle qui sait décider")
    void chainReturnsFirstDecision() {
        SyncRule never = _ -> Optional.empty();
        SyncRule always = situation -> Optional.of(Decision.of(new ForgetEntry(situation.path())));
        Situation situation = fileSituation(UNCHANGED, UNCHANGED, false);

        assertEquals(List.of(new ForgetEntry(PATH)),
                new SyncRuleChain(List.of(never, always, DecisionTable.UNCHANGED_ON_BOTH_SIDES))
                        .decide(situation).orElseThrow().actions());
        assertEquals(Optional.empty(), new SyncRuleChain(List.of(never)).decide(situation));
        assertThrows(IllegalArgumentException.class, () -> new SyncRuleChain(List.of()));
    }

    // outils

    /** Situation d'un fichier ; le registre le connaît si un côté est « = » ou si les deux sont « ⊥ ». */
    private static Situation fileSituation(FileStatus statusA, FileStatus statusB, boolean sameDates) {
        boolean known = statusA == UNCHANGED || statusB == UNCHANGED || (statusA == ABSENT && statusB == ABSENT);
        return new Situation(PATH,
                statusA == ABSENT ? Optional.empty() : file(DATE_A),
                statusB == ABSENT ? Optional.empty() : file(DATE_B),
                known ? Optional.of(RegistryEntry.file(PATH, RECORDED, RECORDED)) : Optional.empty(),
                statusA, statusB, sameDates);
    }

    private static Optional<FileNode> file(Instant date) {
        return Optional.of(new FileEntry(PATH, new FileMetadata(date, 1)));
    }

    private static List<Integer> applicableLines(Situation situation) {
        List<Integer> lines = new ArrayList<>();
        for (DecisionTable line : DecisionTable.values()) {
            if (line.decide(situation).isPresent()) {
                lines.add(line.line());
            }
        }
        return lines;
    }

    private static String describe(Decision decision) {
        if (decision.actions().isEmpty()) {
            return "rien";
        }
        assertEquals(1, decision.actions().size(), "une action par ligne");
        return switch (decision.actions().getFirst()) {
            case CopyFile copy -> "copie " + copy.source() + " -> " + copy.target();
            case CreateDirectory create -> "création du dossier dans " + create.side();
            case DeleteFile delete -> "suppression du fichier dans " + delete.side();
            case DeleteDirectory delete -> "suppression du dossier dans " + delete.side();
            case RecordEntry _ -> "enregistrement";
            case ForgetEntry _ -> "oubli";
            case Conflict _ -> "conflit";
            case KeepBothVersions _ -> "deux versions";
        };
    }
}
