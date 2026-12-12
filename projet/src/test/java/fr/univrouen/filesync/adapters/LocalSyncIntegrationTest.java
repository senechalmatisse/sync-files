package fr.univrouen.filesync.adapters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.adapters.replica.local.LocalReplicaFactory;
import fr.univrouen.filesync.adapters.storage.SyncFileRepository;
import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.plan.SyncPlanner;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.ReplicaFactory;
import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.Snapshot;
import fr.univrouen.filesync.testsupport.PlanRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Le domaine du lot 1 sur de vrais dossiers : profil lu dans {@code p.sync}, côtés ouverts par
 * leur fabrique, plan calculé puis exécuté, registre réenregistré. Les scénarios S1 à S4 et S6
 * passent ici au niveau des briques ; les programmes en ligne de commande les utiliseront aux lots
 * 3 et 4.
 */
@Tag("integration")
@DisplayName("Intégration : domaine, dossiers locaux et p.sync")
class LocalSyncIntegrationTest {

    private static final Instant PAST = Instant.parse("2025-01-01T10:00:00.123Z");
    private static final Instant LATER_PAST = Instant.parse("2025-05-01T10:00:00.456Z");
    private static final Instant FUTURE_1 = Instant.parse("2030-01-01T10:00:00.789Z");
    private static final Instant FUTURE_2 = Instant.parse("2030-01-02T10:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final ProfileName NAME = new ProfileName("p");

    @TempDir
    Path folder;

    private Path a;
    private Path b;
    private SyncFileRepository repository;

    @BeforeEach
    void createProfile() throws IOException {
        a = Files.createDirectories(folder.resolve("A"));
        b = Files.createDirectories(folder.resolve("B"));
        repository = new SyncFileRepository(folder.resolve("etat"));
        repository.create(Profile.builder().name(NAME.value()).sideA(a.toUri()).sideB(b.toUri()).exclude("*.tmp").build());
    }

    @Test
    @DisplayName("S2 et S6 : arborescence et dossier vide recréés, dates conservées, second sync sans action")
    void firstSyncCopiesTheTreeWithDates() throws IOException {
        write(a.resolve("docs/sub/x.txt"), "x", PAST);
        write(a.resolve("a.txt"), "a", LATER_PAST);
        Files.createDirectories(a.resolve("vide"));
        write(a.resolve("brouillon.tmp"), "exclu", PAST);

        sync();

        assertEquals("x", Files.readString(b.resolve("docs/sub/x.txt")));
        assertEquals(PAST, modified(b.resolve("docs/sub/x.txt")), "date de la copie (BUG-06)");
        assertEquals(LATER_PAST, modified(b.resolve("a.txt")));
        assertTrue(Files.isDirectory(b.resolve("vide")), "dossier vide recréé (BUG-05)");
        assertFalse(Files.exists(b.resolve("brouillon.tmp")), "fichier exclu copié");
        assertEquals(List.of("a.txt", "docs", "docs/sub", "docs/sub/x.txt", "vide"), registryPaths());
        assertTrue(sync().isEmpty(), "le second sync doit être vide (idempotence)");
    }

    @Test
    @DisplayName("modifications et suppressions se propagent dans les deux sens, avec leur date")
    void changesAndDeletionsArePropagated() throws IOException {
        write(a.resolve("docs/sub/x.txt"), "x", PAST);
        write(a.resolve("a.txt"), "a", PAST);
        Files.createDirectories(a.resolve("vide"));
        sync();

        write(b.resolve("a.txt"), "a modifié dans B", FUTURE_1);
        Files.delete(a.resolve("docs/sub/x.txt"));
        Files.delete(a.resolve("vide"));
        sync();

        assertEquals("a modifié dans B", Files.readString(a.resolve("a.txt")));
        assertEquals(FUTURE_1, modified(a.resolve("a.txt")));
        assertFalse(Files.exists(b.resolve("docs/sub/x.txt")), "suppression de A non propagée");
        assertFalse(Files.exists(b.resolve("vide")), "dossier supprimé de A encore dans B");
        assertTrue(Files.isDirectory(b.resolve("docs/sub")), "dossier encore présent dans A supprimé de B");
        assertEquals(List.of("a.txt", "docs", "docs/sub"), registryPaths());
        assertTrue(sync().isEmpty());
    }

    @Test
    @DisplayName("S3 : modifié des deux côtés, c'est un conflit et aucune version n'est perdue")
    void conflictLosesNoVersion() throws IOException {
        write(a.resolve("f.txt"), "base", PAST);
        sync();
        write(a.resolve("f.txt"), "modif A", FUTURE_1);
        write(b.resolve("f.txt"), "modif B", FUTURE_2);

        SyncPlan plan = sync();

        assertEquals(1, plan.conflicts().size());
        assertEquals("modif A", Files.readString(a.resolve("f.txt")));
        assertEquals("modif B", Files.readString(b.resolve("f.txt")));
        assertEquals(1, sync().conflicts().size(), "le conflit non résolu reste signalé");
    }

    @Test
    @DisplayName("S1 : premier sync avec deux versions différentes, aucune n'écrase l'autre")
    void firstSyncWithTwoVersionsIsAConflict() throws IOException {
        write(a.resolve("notes.txt"), "version A (ancienne)", PAST);
        write(b.resolve("notes.txt"), "version B (récente)", LATER_PAST);

        SyncPlan plan = sync();

        assertEquals(1, plan.conflicts().size());
        assertEquals("version A (ancienne)", Files.readString(a.resolve("notes.txt")));
        assertEquals("version B (récente)", Files.readString(b.resolve("notes.txt")));
    }

    @Test
    @DisplayName("S4 : supprimé dans A puis modifié dans B, la modification revient dans A")
    void modifiedFileIsNotDeleted() throws IOException {
        write(a.resolve("g.txt"), "base", PAST);
        sync();
        Files.delete(a.resolve("g.txt"));
        write(b.resolve("g.txt"), "modif importante dans B", FUTURE_1);

        sync();

        assertEquals("modif importante dans B", Files.readString(a.resolve("g.txt")));
        assertEquals("modif importante dans B", Files.readString(b.resolve("g.txt")));
    }

    // un sync complet

    /** Lit le profil, parcourt les deux côtés, planifie, exécute et réenregistre le registre. */
    private SyncPlan sync() throws IOException {
        Profile profile = repository.find(NAME).orElseThrow();
        ReplicaFactories factories = ReplicaFactories.of(new LocalReplicaFactory());
        ReplicaFactory factoryA = factories.factoryFor(profile.sideA());
        ReplicaFactory factoryB = factories.factoryFor(profile.sideB());
        FileStore storeA = factoryA.openStore(profile.sideA());
        FileStore storeB = factoryB.openStore(profile.sideB());
        PathSpecification excluded = profile.settings().excluded();

        SyncPlan plan = SyncPlanner.standard(factoryA.changeDetector(), factoryB.changeDetector(), excluded)
                .plan(Snapshot.of(storeA.scan(excluded)), Snapshot.of(storeB.scan(excluded)), profile.registry());
        PlanRunner.Outcome outcome = PlanRunner.run(plan, new Replicas(storeA, storeB), profile.registry(), NOW);

        assertEquals(List.<ActionResult.Failure>of(), outcome.failures(), "actions en échec");
        repository.save(profile.withRegistry(outcome.registry()));
        return plan;
    }

    private List<String> registryPaths() throws IOException {
        Registry registry = repository.find(NAME).orElseThrow().registry();
        assertEquals(NOW, registry.lastSync().orElseThrow());
        return registry.paths().stream().map(RelativePath::value).toList();
    }

    private static void write(Path file, String text, Instant date) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(date));
    }

    private static Instant modified(Path file) throws IOException {
        return Files.getLastModifiedTime(file).toInstant();
    }
}
