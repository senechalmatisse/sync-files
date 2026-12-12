package fr.univrouen.filesync.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncSummary;
import fr.univrouen.filesync.application.store.RetryPolicy;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;
import fr.univrouen.filesync.testsupport.InMemoryProfileRepository;
import fr.univrouen.filesync.testsupport.InMemoryReplicaFactory;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Cas d'usage « synchroniser un profil », sur deux côtés en mémoire.
 */
@DisplayName("Synchroniser un profil")
class SynchronizeTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final Instant T1 = Instant.parse("2026-01-01T08:00:00.100Z");
    private static final Instant T2 = Instant.parse("2026-02-01T08:00:00.200Z");
    private static final Instant T3 = Instant.parse("2026-03-01T08:00:00.300Z");
    private static final ProfileName P = new ProfileName("p");
    private static final String BACKUP = ".filesync-backup/2026-12-10T12-00-00Z/";

    private final InMemoryReplicaFactory sides = new InMemoryReplicaFactory();
    private final InMemoryFileStore a = sides.side("A");
    private final InMemoryFileStore b = sides.side("B");
    private final InMemoryProfileRepository profiles = new InMemoryProfileRepository();
    private final List<SyncEvent> events = new ArrayList<>();
    private final List<Conflict> questions = new ArrayList<>();
    private Function<Conflict, Optional<SyncAction>> answers = _ -> Optional.empty();
    private final List<Duration> pauses = new ArrayList<>();
    private final Synchronize synchronize = new Synchronize(profiles, ReplicaFactories.of(sides),
            conflict -> {
                questions.add(conflict);
                return answers.apply(conflict);
            },
            events::add, Clock.fixed(NOW, ZoneOffset.UTC), new RetryPolicy(3, Duration.ofSeconds(1), pauses::add));

    @BeforeEach
    void createProfile() {
        profiles.create(profile().build());
    }

    @Test
    @DisplayName("premier sync : chaque côté reçoit ce qui lui manque ; le second n'a plus rien à faire")
    void firstSyncThenNothingToDo() throws IOException {
        a.file("docs/f.txt", "f", T1).directory("vide");
        b.file("g.txt", "g", T2);

        SyncSummary first = run(SyncOptions.defaults());

        assertEquals(SyncSummary.Outcome.SUCCESS, first.outcome());
        assertEquals(Optional.of("f"), b.content("docs/f.txt"));
        assertEquals(Optional.of(T1), b.modified("docs/f.txt"));
        assertTrue(b.isDirectory("vide"));
        assertEquals(Optional.of("g"), a.content("g.txt"));
        assertEquals(Optional.of(NOW), registry().lastSync());

        SyncSummary second = run(SyncOptions.defaults());

        assertTrue(plan().isEmpty(), "second sync : plan vide");
        assertEquals(0, second.changes());
    }

    @Test
    @DisplayName("une modification et une suppression d'un côté sont reportées de l'autre")
    void propagatesChangesAndDeletions() throws IOException {
        a.file("m.txt", "v1", T1).file("s.txt", "s", T1);
        run(SyncOptions.defaults());
        a.file("m.txt", "v2", T2);
        b.remove("s.txt");

        SyncSummary summary = run(SyncOptions.defaults());

        assertEquals(Optional.of("v2"), b.content("m.txt"));
        assertFalse(a.exists("s.txt"));
        assertEquals(1, summary.copied());
        assertEquals(1, summary.deleted());
        assertTrue(registry().entry(RelativePath.of("s.txt")).isEmpty());
    }

    @Nested
    @DisplayName("conflits")
    class Conflicts {

        @BeforeEach
        void bothSidesChanged() throws IOException {
            a.file("f.txt", "origine", T1).file("h.txt", "h1", T1);
            run(SyncOptions.defaults());
            a.file("f.txt", "version A", T2).file("h.txt", "h2", T2);
            b.file("f.txt", "version B", T3);
            events.clear();
        }

        @Test
        @DisplayName("toutes les questions sont posées avant la moindre écriture")
        void questionsComeBeforeAnyWrite() throws IOException {
            List<Optional<String>> seenOnB = new ArrayList<>();
            answers = conflict -> {
                seenOnB.add(b.content("h.txt"));
                return conflict.keep(Side.B);
            };

            SyncSummary summary = run(SyncOptions.defaults());

            assertEquals(List.of(Optional.of("h1")), seenOnB, "h.txt déjà copié au moment de la question");
            assertEquals(Optional.of("version B"), a.content("f.txt"));
            assertEquals(Optional.of("h2"), b.content("h.txt"));
            assertEquals(SyncSummary.Outcome.SUCCESS, summary.outcome());
        }

        @Test
        @DisplayName("un conflit sans réponse ne touche à rien et sera reposé au prochain sync")
        void unresolvedConflictIsAskedAgain() throws IOException {
            SyncSummary summary = run(SyncOptions.defaults());

            assertEquals(SyncSummary.Outcome.UNRESOLVED_CONFLICTS, summary.outcome());
            assertEquals(Optional.of("version A"), a.content("f.txt"));
            assertEquals(Optional.of("version B"), b.content("f.txt"));
            assertEquals(1, questions.size());

            run(SyncOptions.defaults());

            assertEquals(2, questions.size());
        }

        @Test
        @DisplayName("--on-conflict remplace la politique du profil, sans question")
        void optionOverridesThePolicy() throws IOException {
            run(new SyncOptions(false, false, false, Optional.of(ConflictPolicy.NEWEST)));

            assertTrue(questions.isEmpty());
            assertEquals(Optional.of("version B"), a.content("f.txt"));
        }

        @Test
        @DisplayName("keep-both : les deux versions restent des deux côtés, puis plus rien à faire")
        void keepBothConverges() throws IOException {
            SyncSummary summary = run(new SyncOptions(false, false, false, Optional.of(ConflictPolicy.KEEP_BOTH)));

            String copy = "f (conflit A 2026-12-10).txt";
            assertEquals(1, summary.bothVersionsKept());
            for (InMemoryFileStore side : List.of(a, b)) {
                assertEquals(Optional.of("version B"), side.content("f.txt"));
                assertEquals(Optional.of("version A"), side.content(copy));
            }

            run(SyncOptions.defaults());

            assertTrue(plan().isEmpty());
        }

        @Test
        @DisplayName("keep-both ne prend pas le nom d'un fichier exclu, qu'il écraserait")
        void keepBothAvoidsExcludedNames() throws IOException {
            profiles.save(profiles.find(P).orElseThrow().toBuilder()
                    .exclude("/f (conflit A 2026-12-10).txt").build());
            b.file("f (conflit A 2026-12-10).txt", "fichier exclu", T1);

            run(new SyncOptions(false, false, false, Optional.of(ConflictPolicy.KEEP_BOTH)));

            assertEquals(Optional.of("fichier exclu"), b.content("f (conflit A 2026-12-10).txt"));
            assertEquals(Optional.of("version A"), b.content("f (conflit A 2026-12-10 2).txt"));
        }

        @Test
        @DisplayName("une simulation ne pose aucune question et laisse les conflits en l'état")
        void dryRunNeverAsks() throws IOException {
            SyncSummary summary = run(new SyncOptions(true, false, false, Optional.empty()));

            assertTrue(questions.isEmpty());
            assertEquals(SyncSummary.Outcome.UNRESOLVED_CONFLICTS, summary.outcome());
            assertEquals(Optional.of("h1"), b.content("h.txt"));
        }
    }

    @Test
    @DisplayName("un échec n'arrête pas les autres actions, et le registre ne retient que les réussites")
    void failureDoesNotStopTheOthers() throws IOException {
        a.file("x.txt", "x", T1).file("y.txt", "y", T1);
        b.failOn("x.txt");

        SyncSummary summary = run(SyncOptions.defaults());

        assertEquals(SyncSummary.Outcome.FAILURES, summary.outcome());
        assertEquals(1, summary.failures().size());
        assertEquals(Optional.of("y"), b.content("y.txt"));
        assertTrue(registry().entry(RelativePath.of("x.txt")).isEmpty(), "x.txt sera recopié au prochain sync");
        assertTrue(registry().entry(RelativePath.of("y.txt")).isPresent());
    }

    @Nested
    @DisplayName("garde-fou : un côté vidé alors que le registre ne l'est pas")
    class Guard {

        private Registry before;

        @BeforeEach
        void sideBEmptied() throws IOException {
            a.file("f.txt", "f", T1);
            run(SyncOptions.defaults());
            b.remove("f.txt");
            before = registry();
        }

        @Test
        @DisplayName("le sync est refusé, rien n'est modifié")
        void refused() {
            UnsafeSyncException refused = assertThrows(UnsafeSyncException.class,
                    () -> run(SyncOptions.defaults()));

            assertTrue(refused.getMessage().contains("--force"), refused.getMessage());
            assertTrue(a.exists("f.txt"));
            assertEquals(before, registry());
        }

        @Test
        @DisplayName("--force propage la suppression")
        void forced() throws IOException {
            run(new SyncOptions(false, false, true, Optional.empty()));

            assertFalse(a.exists("f.txt"));
        }

        @Test
        @DisplayName("une simulation montre ce qui serait supprimé, sans rien supprimer ni enregistrer")
        void dryRunShowsTheDeletion() throws IOException {
            SyncSummary summary = run(new SyncOptions(true, false, false, Optional.empty()));

            assertTrue(summary.dryRun());
            assertEquals(1, summary.deleted());
            assertTrue(a.exists("f.txt"));
            assertEquals(before, registry());
        }
    }

    @Test
    @DisplayName("--backup garde la version remplacée, sur son côté, hors de la synchronisation")
    void backupKeepsThePreviousVersion() throws IOException {
        a.file("f.txt", "v1", T1);
        run(SyncOptions.defaults());
        a.file("f.txt", "v2", T2);

        run(new SyncOptions(false, true, false, Optional.empty()));

        assertEquals(Optional.of("v2"), b.content("f.txt"));
        assertEquals(Optional.of("v1"), b.content(BACKUP + "f.txt"));
        assertEquals(Optional.of(T1), b.modified(BACKUP + "f.txt"));

        run(SyncOptions.defaults());

        assertTrue(plan().isEmpty(), "le dossier des sauvegardes n'est jamais synchronisé");
        assertFalse(a.exists(".filesync-backup"));
    }

    @Test
    @DisplayName("les écouteurs voient le début, le plan, chaque action, puis le bilan")
    void listenersSeeTheWholeSync() throws IOException {
        a.file("f.txt", "f", T1);

        SyncSummary summary = run(SyncOptions.defaults());

        assertInstanceOf(SyncEvent.Started.class, events.get(0));
        SyncPlan plan = assertInstanceOf(SyncEvent.PlanReady.class, events.get(1)).plan();
        assertEquals(plan.size(), events.stream().filter(SyncEvent.ActionDone.class::isInstance).count());
        assertEquals(new SyncEvent.Finished(summary), events.getLast());
    }

    @Test
    @DisplayName("profil inconnu, côté illisible : rien n'est fait")
    void errorsBeforeAnyChange() {
        assertThrows(ProfileNotFoundException.class,
                () -> synchronize.execute(new ProfileName("inconnu"), SyncOptions.defaults()));
        profiles.save(profile().sideB(InMemoryReplicaFactory.location("absent")).build());

        assertThrows(IOException.class, () -> run(SyncOptions.defaults()));
        assertTrue(events.isEmpty());
    }

    @Nested
    @DisplayName("côtés distants")
    class RemoteSides {

        @Test
        @DisplayName("ouverture, parcours et écriture qui échouent pour une raison passagère sont recommencés")
        void transientFailuresAreRetried() throws IOException {
            a.file("f.txt", "f", T1).failTransiently("", 1);
            b.failTransiently("f.txt", 2);
            sides.failOpenTransiently("B", 1);

            SyncSummary summary = run(SyncOptions.defaults());

            assertEquals(1, summary.copied());
            assertTrue(summary.failures().isEmpty(), summary.failures().toString());
            assertEquals(Optional.of("f"), b.content("f.txt"));
            assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(1),
                    Duration.ofSeconds(2)), pauses, "pauses : ouverture de B, parcours de A, deux écritures");
            assertEquals(List.of("B OPEN  2/3", "A SCAN  2/3", "B WRITE f.txt 2/3", "B WRITE f.txt 3/3"),
                    retries());
        }

        @Test
        @DisplayName("une écriture qui échoue encore à la troisième tentative devient un échec de l'action")
        void persistentFailureBecomesAnActionFailure() throws IOException {
            a.file("f.txt", "f", T1);
            b.failTransiently("f.txt", 3);

            SyncSummary summary = run(SyncOptions.defaults());

            assertEquals(1, summary.failures().size());
            assertTrue(summary.failures().getFirst().reason().contains("Coupure simulée"), summary.failures().toString());
            assertFalse(b.exists("f.txt"));
            assertTrue(registry().entry(RelativePath.of("f.txt")).isEmpty(), "un échec n'entre pas au registre");
        }

        @Test
        @DisplayName("un côté qui date lui-même les fichiers : l'écart est compté, le sync suivant n'a rien à faire")
        void datesNotKeptAreCountedWithoutDisturbingTheNextSync() throws IOException {
            InMemoryFileStore server = sides.register("B", new InMemoryFileStore().settingOwnDates(NOW));
            a.file("f.txt", "f", T1);

            SyncSummary first = run(SyncOptions.defaults());

            assertEquals(1, first.datesNotKept());
            assertTrue(events.contains(new SyncEvent.DateNotKept(Side.B, RelativePath.of("f.txt"), T1, NOW)),
                    events.toString());
            assertEquals(Optional.of(NOW), server.modified("f.txt"));
            SyncSummary second = run(SyncOptions.defaults());
            assertEquals(0, second.changes());
            assertEquals(0, second.datesNotKept());
        }

        private List<String> retries() {
            List<String> retries = new ArrayList<>();
            for (SyncEvent event : events) {
                if (event instanceof SyncEvent.Retrying retrying) {
                    retries.add(retrying.side() + " " + retrying.operation() + " " + retrying.path() + " "
                            + retrying.attempt() + "/" + retrying.maxAttempts());
                }
            }
            return retries;
        }
    }

    private Profile.Builder profile() {
        return Profile.builder().name("p")
                .sideA(InMemoryReplicaFactory.location("A"))
                .sideB(InMemoryReplicaFactory.location("B"));
    }

    private SyncSummary run(SyncOptions options) throws IOException {
        events.clear();
        return synchronize.execute(P, options);
    }

    private Registry registry() {
        return profiles.find(P).orElseThrow().registry();
    }

    private SyncPlan plan() {
        for (SyncEvent event : events) {
            if (event instanceof SyncEvent.PlanReady(SyncPlan plan)) {
                return plan;
            }
        }
        throw new AssertionError("aucun plan publié");
    }
}
