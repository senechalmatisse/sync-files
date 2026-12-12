package fr.univrouen.filesync.application.conflict;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.KeepBothVersions;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Stratégies de résolution des conflits et choix d'après la politique du profil.
 */
@DisplayName("Stratégies de conflit")
class ConflictStrategiesTest {

    private static final Instant OLDER = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant NEWER = Instant.parse("2026-01-02T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-12-10");
    private static final ConflictResolutionStrategy ASK = _ -> Optional.empty();

    @Test
    @DisplayName("newest garde la version la plus récente, de quelque côté qu'elle soit")
    void newestWinsKeepsTheNewerVersion() {
        assertEquals(Side.B, kept(NewestWins.INSTANCE.resolve(conflict("f.txt", OLDER, NEWER))));
        assertEquals(Side.A, kept(NewestWins.INSTANCE.resolve(conflict("f.txt", NEWER, OLDER))));
    }

    @Test
    @DisplayName("prefer-a et prefer-b gardent toujours le même côté")
    void preferSideAlwaysKeepsTheSameSide() {
        assertEquals(Side.A, kept(new PreferSide(Side.A).resolve(conflict("f.txt", OLDER, NEWER))));
        assertEquals(Side.B, kept(new PreferSide(Side.B).resolve(conflict("f.txt", NEWER, OLDER))));
    }

    @Test
    @DisplayName("skip et les conflits fichier contre dossier restent sans réponse")
    void someConflictsStayUnresolved() {
        Conflict mismatch = new Conflict(RelativePath.of("d"), Conflict.Reason.FILE_AND_DIRECTORY,
                Optional.of(new FileEntry(RelativePath.of("d"), new FileMetadata(NEWER, 1))),
                Optional.of(new DirectoryEntry(RelativePath.of("d"), List.of())));

        assertEquals(Optional.empty(), SkipConflicts.INSTANCE.resolve(conflict("f.txt", OLDER, NEWER)));
        assertEquals(Optional.empty(), NewestWins.INSTANCE.resolve(mismatch));
        assertEquals(Optional.empty(), new PreferSide(Side.A).resolve(mismatch));
        assertEquals(Optional.empty(), new KeepBoth(TODAY, _ -> false).resolve(mismatch));
    }

    @Test
    @DisplayName("keep-both : la plus récente garde le nom, l'autre est renommée avec son côté et la date")
    void keepBothRenamesTheOlderVersion() {
        KeepBothVersions both = assertInstanceOf(KeepBothVersions.class,
                new KeepBoth(TODAY, _ -> false).resolve(conflict("docs/notes.txt", NEWER, OLDER)).orElseThrow());

        assertEquals(Side.A, both.kept());
        assertEquals(RelativePath.of("docs/notes (conflit B 2026-12-10).txt"), both.copyPath());
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("copyNames")
    @DisplayName("nom de la version écartée")
    void copyNames(String path, String expected) {
        assertEquals(RelativePath.of(expected), KeepBoth.copyName(RelativePath.of(path), Side.A, TODAY, 1));
    }

    static List<Arguments> copyNames() {
        return List.of(
                Arguments.of("notes.txt", "notes (conflit A 2026-12-10).txt"),
                Arguments.of("a/b/archive.tar.gz", "a/b/archive.tar (conflit A 2026-12-10).gz"),
                Arguments.of("Makefile", "Makefile (conflit A 2026-12-10)"),
                Arguments.of(".bashrc", ".bashrc (conflit A 2026-12-10)"));
    }

    @Test
    @DisplayName("keep-both ne prend jamais un nom déjà pris, ni deux fois le même nom")
    void keepBothNeverReusesAName() {
        Set<RelativePath> existing = Set.of(RelativePath.of("notes (conflit B 2026-12-10).txt"));
        KeepBoth strategy = new KeepBoth(TODAY, existing::contains);

        KeepBothVersions first = (KeepBothVersions) strategy.resolve(conflict("notes.txt", NEWER, OLDER)).orElseThrow();
        KeepBothVersions second = (KeepBothVersions) strategy.resolve(conflict("notes.txt", NEWER, OLDER)).orElseThrow();

        assertEquals(RelativePath.of("notes (conflit B 2026-12-10 2).txt"), first.copyPath());
        assertEquals(RelativePath.of("notes (conflit B 2026-12-10 3).txt"), second.copyPath());
    }

    @Test
    @DisplayName("chaque politique du profil donne sa stratégie ; ask donne la stratégie interactive")
    void eachPolicyHasItsStrategy() {
        KeepBoth keepBoth = new KeepBoth(TODAY, _ -> false);

        assertSame(ASK, ConflictStrategies.forPolicy(ConflictPolicy.ASK, ASK, () -> keepBoth));
        assertSame(NewestWins.INSTANCE, ConflictStrategies.forPolicy(ConflictPolicy.NEWEST, ASK, () -> keepBoth));
        assertSame(keepBoth, ConflictStrategies.forPolicy(ConflictPolicy.KEEP_BOTH, ASK, () -> keepBoth));
        assertEquals(new PreferSide(Side.A), ConflictStrategies.forPolicy(ConflictPolicy.PREFER_A, ASK, () -> keepBoth));
        assertEquals(new PreferSide(Side.B), ConflictStrategies.forPolicy(ConflictPolicy.PREFER_B, ASK, () -> keepBoth));
        assertSame(SkipConflicts.INSTANCE, ConflictStrategies.forPolicy(ConflictPolicy.SKIP, ASK, () -> keepBoth));
    }

    private static Conflict conflict(String path, Instant dateA, Instant dateB) {
        RelativePath file = RelativePath.of(path);
        return new Conflict(file, Conflict.Reason.CHANGED_ON_BOTH_SIDES,
                Optional.of(new FileEntry(file, new FileMetadata(dateA, 1))),
                Optional.of(new FileEntry(file, new FileMetadata(dateB, 1))));
    }

    private static Side kept(Optional<SyncAction> resolution) {
        return assertInstanceOf(CopyFile.class, resolution.orElseThrow()).source();
    }
}
