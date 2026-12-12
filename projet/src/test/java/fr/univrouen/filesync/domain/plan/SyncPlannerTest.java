package fr.univrouen.filesync.domain.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.ForgetEntry;
import fr.univrouen.filesync.domain.action.KeepBothVersions;
import fr.univrouen.filesync.domain.action.RecordEntry;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.change.ChangeDetector;
import fr.univrouen.filesync.domain.change.ExactDateDetector;
import fr.univrouen.filesync.domain.change.SecondPrecisionDateDetector;
import fr.univrouen.filesync.domain.filter.GlobSpecification;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Le planificateur sur des côtés en mémoire : scénarios de la revue, dossiers, exclusions,
 * précision des dates et idempotence.
 */
@DisplayName("Planification d'un sync")
class SyncPlannerTest {

    private static final Instant T0 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-02-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-03-01T10:00:00Z");

    private final InMemoryFileStore a = new InMemoryFileStore();
    private final InMemoryFileStore b = new InMemoryFileStore();

    // scénarios de la revue

    @Test
    @DisplayName("S1 : premier sync, même fichier à des dates différentes : conflit, rien n'est écrasé")
    void s1FirstSyncWithDifferentDatesIsAConflict() {
        a.file("notes.txt", "version A", T0);
        b.file("notes.txt", "version B", T1);

        assertEquals(List.of("conflit notes.txt : modifié des deux côtés depuis le dernier sync"),
                describe(plan(Registry.empty())));
    }

    @Test
    @DisplayName("S1 : premier sync, même fichier à la même date : enregistré sans copie")
    void s1FirstSyncWithSameDateIsRecorded() {
        a.file("notes.txt", "pareil", T0);
        b.file("notes.txt", "pareil", T0);

        assertEquals(List.of("enregistrement notes.txt"), describe(plan(Registry.empty())));
    }

    @Test
    @DisplayName("S2 : sous-dossiers et dossier vide créés avant la copie")
    void s2DirectoriesAreCreatedBeforeCopies() {
        a.file("docs/sub/x.txt", "x", T0).directory("vide");

        assertEquals(List.of(
                "création du dossier docs dans B",
                "création du dossier docs/sub dans B",
                "création du dossier vide dans B",
                "copie docs/sub/x.txt A -> B"), describe(plan(Registry.empty())));
    }

    @Test
    @DisplayName("S3 : modifié des deux côtés : conflit posé avant toute copie")
    void s3ChangedOnBothSidesIsAConflict() {
        a.file("f.txt", "modif A", T1);
        b.file("f.txt", "modif B", T2);

        assertEquals(List.of("conflit f.txt : modifié des deux côtés depuis le dernier sync"),
                describe(plan(registryOf(RegistryEntry.file(RelativePath.of("f.txt"), T0, T0)))));
    }

    @Test
    @DisplayName("S4 : supprimé dans A, modifié dans B : recopié dans A, jamais supprimé")
    void s4ModifiedFileIsNeverDeleted() {
        b.file("g.txt", "modif importante", T1);

        assertEquals(List.of("copie g.txt B -> A"),
                describe(plan(registryOf(RegistryEntry.file(RelativePath.of("g.txt"), T0, T0)))));
    }

    @Test
    @DisplayName("S6 : modifié dans A seulement : copié dans B")
    void s6OneSidedChangeIsCopied() {
        a.file("h.txt", "modif A", T1);
        b.file("h.txt", "base", T0);

        assertEquals(List.of("copie h.txt A -> B"),
                describe(plan(registryOf(RegistryEntry.file(RelativePath.of("h.txt"), T0, T0)))));
    }

    @Test
    @DisplayName("supprimé dans A, inchangé dans B : supprimé dans B")
    void deletionIsPropagated() {
        b.file("f.txt", "base", T0);

        assertEquals(List.of("suppression du fichier f.txt dans B"),
                describe(plan(registryOf(RegistryEntry.file(RelativePath.of("f.txt"), T0, T0)))));
    }

    // dossiers

    @Test
    @DisplayName("dossier supprimé dans A : contenu supprimé dans B, puis le dossier")
    void deletedDirectoryIsRemovedAfterItsContent() {
        b.file("d/f.txt", "base", T0);

        SyncPlan plan = plan(registryOf(
                RegistryEntry.directory(RelativePath.of("d")),
                RegistryEntry.file(RelativePath.of("d/f.txt"), T0, T0)));

        assertEquals(List.of("suppression du fichier d/f.txt dans B", "suppression du dossier d dans B"),
                describe(plan));
    }

    @Test
    @DisplayName("dossier supprimé dans A mais complété dans B : gardé, recréé dans A pour le nouveau fichier")
    void directoryWithNewContentIsKept() {
        b.file("d/f.txt", "base", T0).file("d/nouveau.txt", "nouveau", T1);

        SyncPlan plan = plan(registryOf(
                RegistryEntry.directory(RelativePath.of("d")),
                RegistryEntry.file(RelativePath.of("d/f.txt"), T0, T0)));

        assertEquals(List.of(
                "création du dossier d dans A",
                "copie d/nouveau.txt B -> A",
                "suppression du fichier d/f.txt dans B"), describe(plan));
    }

    @Test
    @DisplayName("fichier face à un dossier : un conflit, et rien sous ce chemin")
    void fileFacingDirectoryBlocksItsSubtree() {
        a.file("x", "fichier", T0);
        b.file("x/f.txt", "dans un dossier", T0);

        assertEquals(List.of("conflit x : fichier d'un côté, dossier de l'autre"), describe(plan(Registry.empty())));
    }

    @Test
    @DisplayName("chemins exclus : ni copiés, ni oubliés du registre")
    void excludedPathsAreIgnored() {
        a.file("a.tmp", "brouillon", T0).file("build/out.bin", "binaire", T0).file("garde.txt", "g", T0);
        Registry registry = registryOf(RegistryEntry.file(RelativePath.of("ancien.tmp"), T0, T0));
        SyncPlanner planner = SyncPlanner.standard(ExactDateDetector.INSTANCE, ExactDateDetector.INSTANCE,
                GlobSpecification.of(List.of("*.tmp", "build")));

        assertEquals(List.of("copie garde.txt A -> B"),
                describe(planner.plan(a.snapshot(), b.snapshot(), registry)));
    }

    @Test
    @DisplayName("le plan s'ordonne : dossiers, copies, enregistrements, suppressions, oublis, conflits")
    void planIsOrderedForExecution() {
        a.file("conflit.txt", "A", T1).file("nouveau/n.txt", "n", T0).file("pareil.txt", "p", T0)
                .file("supprime/s.txt", "s", T0);
        b.file("conflit.txt", "B", T2).file("pareil.txt", "p", T0);
        Registry registry = registryOf(
                RegistryEntry.file(RelativePath.of("conflit.txt"), T0, T0),
                RegistryEntry.file(RelativePath.of("disparu.txt"), T0, T0),
                RegistryEntry.directory(RelativePath.of("supprime")),
                RegistryEntry.file(RelativePath.of("supprime/s.txt"), T0, T0));

        assertEquals(List.of(
                "création du dossier nouveau dans B",
                "copie nouveau/n.txt A -> B",
                "enregistrement pareil.txt",
                "suppression du fichier supprime/s.txt dans A",
                "suppression du dossier supprime dans A",
                "oubli disparu.txt",
                "conflit conflit.txt : modifié des deux côtés depuis le dernier sync"), describe(plan(registry)));
    }

    // exécution et idempotence

    @Test
    @DisplayName("après un sync, A et B sont identiques et un second sync n'a rien à faire")
    void secondSyncHasNothingToDo() {
        a.file("docs/a.txt", "a", T0).file("docs/sub/b.txt", "b", T1).directory("vide");
        b.file("c.txt", "c", T2).file("docs/d.txt", "d", T0);

        Registry registry = execute(plan(Registry.empty()), Registry.empty());
        assertSameContent();
        assertTrue(plan(registry).isEmpty(), "second plan : " + describe(plan(registry)));

        a.file("docs/a.txt", "a modifié", T2).remove("vide");
        b.remove("docs/d.txt").file("docs/sub/nouveau.txt", "nouveau", T1);
        registry = execute(plan(registry), registry);
        assertSameContent();
        assertEquals(List.of("c.txt", "docs", "docs/a.txt", "docs/sub", "docs/sub/b.txt", "docs/sub/nouveau.txt"),
                a.paths());
        assertTrue(plan(registry).isEmpty(), "troisième plan : " + describe(plan(registry)));
    }

    @Test
    @DisplayName("côté B à la seconde, comme WebDAV : la copie tronquée n'est pas vue comme modifiée")
    void secondPrecisionSideStaysInSync() {
        InMemoryFileStore webdav = InMemoryFileStore.withSecondPrecision();
        a.file("f.txt", "contenu", Instant.parse("2026-01-01T10:00:00.700Z"));
        SyncPlanner planner = planner(SecondPrecisionDateDetector.INSTANCE);

        Registry registry = execute(planner.plan(a.snapshot(), webdav.snapshot(), Registry.empty()),
                new Replicas(a, webdav), Registry.empty());

        assertEquals(Optional.of(Instant.parse("2026-01-01T10:00:00Z")), webdav.modified("f.txt"));
        assertEquals(RegistryEntry.file(RelativePath.of("f.txt"),
                Instant.parse("2026-01-01T10:00:00.700Z"), Instant.parse("2026-01-01T10:00:00Z")),
                registry.entry(RelativePath.of("f.txt")).orElseThrow());
        assertTrue(planner.plan(a.snapshot(), webdav.snapshot(), registry).isEmpty(), "second plan vide");
    }

    @Test
    @DisplayName("côté B à la seconde : même fichier des deux côtés à la même seconde, enregistré")
    void sameSecondOnBothSidesIsRecorded() {
        InMemoryFileStore webdav = InMemoryFileStore.withSecondPrecision().file("f.txt", "x", T0);
        a.file("f.txt", "x", T0.plusMillis(400));
        SyncPlanner planner = planner(SecondPrecisionDateDetector.INSTANCE);

        assertEquals(List.of("enregistrement f.txt"),
                describe(planner.plan(a.snapshot(), webdav.snapshot(), Registry.empty())));
    }

    @Test
    @DisplayName("un conflit résolu en gardant B devient une copie de B vers A")
    void resolvedConflictBecomesACopy() {
        a.file("f.txt", "A", T1);
        b.file("f.txt", "B", T2);

        SyncPlan resolved = plan(Registry.empty()).resolveConflicts(conflict -> conflict.keep(Side.B));

        assertEquals(List.of("copie f.txt B -> A"), describe(resolved));
        execute(resolved, Registry.empty());
        assertEquals(Optional.of("B"), a.content("f.txt"));
        assertEquals(Optional.of(T2), a.modified("f.txt"));
    }

    // outils

    private static SyncPlanner planner(ChangeDetector detectorB) {
        return SyncPlanner.standard(ExactDateDetector.INSTANCE, detectorB, PathSpecification.none());
    }

    private SyncPlan plan(Registry registry) {
        return planner(ExactDateDetector.INSTANCE)
                .plan(a.snapshot(), b.snapshot(), registry);
    }

    private Registry execute(SyncPlan plan, Registry registry) {
        return execute(plan, new Replicas(a, b), registry);
    }

    private static Registry execute(SyncPlan plan, Replicas replicas, Registry registry) {
        List<RegistryChange> changes = new ArrayList<>();
        for (SyncAction action : plan.actions()) {
            ActionResult.Success success = assertInstanceOf(ActionResult.Success.class, action.execute(replicas),
                    "résultat de " + action);
            changes.add(success.change());
        }
        return registry.applyAll(changes);
    }

    private void assertSameContent() {
        assertEquals(a.paths(), b.paths(), "mêmes chemins dans A et B");
        for (String path : a.paths()) {
            assertEquals(a.content(path), b.content(path), "contenu de " + path);
            assertEquals(a.modified(path), b.modified(path), "date de " + path);
        }
    }

    private static Registry registryOf(RegistryEntry... entries) {
        return Registry.of(List.of(entries), T0);
    }

    private static List<String> describe(SyncPlan plan) {
        List<String> lines = new ArrayList<>();
        for (SyncAction action : plan.actions()) {
            lines.add(switch (action) {
                case CopyFile copy -> "copie " + copy.path() + " " + copy.source() + " -> " + copy.target();
                case CreateDirectory create -> "création du dossier " + create.path() + " dans " + create.side();
                case DeleteFile delete -> "suppression du fichier " + delete.path() + " dans " + delete.side();
                case DeleteDirectory delete -> "suppression du dossier " + delete.path() + " dans " + delete.side();
                case RecordEntry entry -> "enregistrement " + entry.path();
                case ForgetEntry forget -> "oubli " + forget.path();
                case Conflict conflict -> "conflit " + conflict.path() + " : " + conflict.reason().description();
                case KeepBothVersions both -> "deux versions " + both.path() + " : " + both.kept() + " gardé, copie "
                        + both.copyPath();
            });
        }
        return lines;
    }
}
