package fr.univrouen.filesync.adapters.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncSummary;
import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.KeepBothVersions;
import fr.univrouen.filesync.domain.action.RecordEntry;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.Statistics;
import fr.univrouen.filesync.testsupport.Console;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Vues texte : progression d'un sync et état d'un profil.
 */
@DisplayName("Vues texte")
class ViewsTest {

    private static final Instant T = Instant.parse("2026-01-02T10:00:00Z");
    private static final RelativePath F = RelativePath.of("docs/f.txt");
    private static final FileMetadata M = new FileMetadata(T, 3);
    private static final RegistryChange CHANGE = new RegistryChange.Remove(F);
    private static final Conflict CONFLICT = new Conflict(F, Conflict.Reason.CHANGED_ON_BOTH_SIDES,
            Optional.of(new FileEntry(F, M)), Optional.of(new FileEntry(F, M)));

    private final Console console = new Console();
    private final ConsoleProgressView progress = ConsoleProgressView.normal(console.stream());

    @Test
    @DisplayName("progression : une ligne par fichier touché, puis le bilan")
    void progressLines() {
        progress.on(started(false));
        progress.on(new SyncEvent.StoreAccess(Side.B, SyncEvent.StoreAccess.Operation.WRITE, F));
        done(new CopyFile(F, Side.A, M));
        done(new DeleteFile(RelativePath.of("g.txt"), Side.B));
        done(new CreateDirectory(RelativePath.of("docs"), Side.B));
        done(new KeepBothVersions(F, Side.B, RelativePath.of("docs/f (conflit A 2026-12-10).txt"), M, M));
        done(new RecordEntry(RegistryEntry.directory(RelativePath.of("vide"))));
        progress.on(new SyncEvent.ActionDone(new ActionResult.Failure(new CopyFile(RelativePath.of("x"), Side.B, M),
                "disque plein")));
        progress.on(new SyncEvent.Finished(new SyncSummary(false, 1, 1, 1, 0, 1, 0,
                List.of(new ActionResult.Failure(new CopyFile(RelativePath.of("x"), Side.B, M), "disque plein")),
                List.of())));

        assertEquals("""
                Synchronisation du profil p
                  A : file:///a/
                  B : file:///b/
                copie de A vers B : docs/f.txt
                suppression dans B : g.txt
                dossier créé dans B : docs/
                deux versions gardées : docs/f.txt (version de B) et docs/f (conflit A 2026-12-10).txt \
                (version de A), des deux côtés
                ÉCHEC copie de B vers A : x : disque plein

                Bilan : 1 copie, 1 suppression, 1 dossier créé, 1 conflit résolu en gardant les deux versions ; \
                0 conflit non résolu, 1 échec.
                """, console.text());
    }

    @Test
    @DisplayName("rien à faire : une seule phrase")
    void nothingToDo() {
        progress.on(new SyncEvent.Finished(new SyncSummary(false, 0, 0, 0, 0, 0, 0, List.of(), List.of())));

        assertEquals("\nRien à faire : les deux côtés sont déjà synchronisés.\n", console.text());
    }

    @Test
    @DisplayName("simulation : annoncée au début et rappelée dans le bilan")
    void dryRun() {
        progress.on(started(true));
        progress.on(new SyncEvent.ActionDone(new ActionResult.Skipped(CONFLICT, "non résolu")));
        progress.on(new SyncEvent.Finished(new SyncSummary(true, 2, 0, 0, 0, 0, 0, List.of(), List.of(CONFLICT))));

        String text = console.text();
        assertTrue(text.startsWith("Synchronisation du profil p (simulation : rien ne sera modifié)\n"), text);
        assertTrue(text.contains("conflit non résolu : docs/f.txt (modifié des deux côtés depuis le dernier sync)\n"));
        assertTrue(text.contains("Bilan de la simulation, rien n'a été modifié : 2 copies ; 1 conflit non résolu, "
                + "0 échec.\n"), text);
        assertFalse(text.contains("relancez"), "pas de conseil après une simulation");
    }

    @Test
    @DisplayName("reprise après un échec passager : toujours signalée, avec la pause et la cause")
    void retriesAreAlwaysShown() {
        progress.on(new SyncEvent.Retrying(Side.B, SyncEvent.StoreAccess.Operation.WRITE, F, 2, 3,
                Duration.ofSeconds(1), "PUT http://h/f : 503 (service indisponible)"));
        progress.on(new SyncEvent.Retrying(Side.A, SyncEvent.StoreAccess.Operation.OPEN, RelativePath.ROOT, 3, 3,
                Duration.ofMillis(1500), "connexion impossible"));

        assertEquals("""
                  ↻ B : écriture de docs/f.txt : tentative 2 sur 3 dans 1 s (PUT http://h/f : 503 (service indisponible))
                  ↻ A : ouverture : tentative 3 sur 3 dans 1500 ms (connexion impossible)
                """, console.text());
    }

    @Test
    @DisplayName("dates non gardées : comptées au bilan, détaillées seulement avec --verbose")
    void datesNotKept() {
        progress.on(new SyncEvent.DateNotKept(Side.B, F, T, T.plusSeconds(90)));
        progress.on(new SyncEvent.Finished(new SyncSummary(false, 1, 0, 0, 0, 0, 1, List.of(), List.of())));
        ConsoleProgressView verbose = ConsoleProgressView.verbose(console.stream());
        verbose.on(new SyncEvent.DateNotKept(Side.B, F, T.plusMillis(250), T.plusSeconds(90)));
        verbose.on(new SyncEvent.Finished(new SyncSummary(false, 2, 0, 0, 0, 0, 2, List.of(), List.of())));

        assertEquals("""

                Bilan : 1 copie ; 0 conflit non résolu, 0 échec.
                1 fichier écrit n'a pas gardé sa date d'origine : le serveur date lui-même ce qu'il reçoit. \
                Le registre garde la date de chaque côté, la prochaine synchronisation n'en est pas perturbée.
                  · B : date de docs/f.txt non conservée (demandée 2026-01-02T10:00:00Z, obtenue 2026-01-02T10:01:30Z)

                Bilan : 2 copies ; 0 conflit non résolu, 0 échec.
                2 fichiers écrits n'ont pas gardé leur date d'origine : le serveur date lui-même ce qu'il reçoit. \
                Le registre garde la date de chaque côté, la prochaine synchronisation n'en est pas perturbée.
                """, console.text());
    }

    @Test
    @DisplayName("conflits non résolus : le bilan dit comment les régler")
    void unresolvedHint() {
        progress.on(new SyncEvent.Finished(new SyncSummary(false, 0, 0, 0, 0, 0, 0, List.of(), List.of(CONFLICT))));

        assertTrue(console.text().contains("Bilan : aucune modification ; 1 conflit non résolu, 0 échec.\n"));
        assertTrue(console.text().contains("--on-conflict=newest"));
    }

    @Test
    @DisplayName("état d'un profil : côtés, réglages, dernier sync et entrées du registre")
    void status() {
        Registry registry = Registry.empty()
                .apply(new RegistryChange.Put(RegistryEntry.directory(RelativePath.of("docs"))))
                .apply(new RegistryChange.Put(RegistryEntry.file(F, T, T.plusSeconds(60))))
                .withLastSync(T.plusSeconds(3600));
        Profile profile = Profile.builder().name("p").sideA(URI.create("file:///a/")).sideB(URI.create("file:///b/"))
                .exclude("*.tmp").registry(registry).build();

        new TextStatusView(console.stream(), ZoneOffset.UTC).render(profile);

        assertEquals("""
                Profil : p
                  Côté A : file:///a/
                  Côté B : file:///b/
                  Exclusions : *.tmp
                  Conflits : ask
                  Dernier sync : 2026-01-02 11:00:00
                Registre : 2 entrées
                  docs/
                  docs/f.txt  (A : 2026-01-02 10:00:00, B : 2026-01-02 10:01:00)
                """, console.text());
    }

    @Test
    @DisplayName("détail (--verbose) : contenu des côtés, taille du plan, chaque opération")
    void verboseDetails() {
        ConsoleProgressView verbose = ConsoleProgressView.verbose(console.stream());

        verbose.on(started(false));
        verbose.on(new SyncEvent.PlanReady(SyncPlan.of(List.of(new CopyFile(F, Side.A, M), CONFLICT))));
        verbose.on(new SyncEvent.StoreAccess(Side.A, SyncEvent.StoreAccess.Operation.READ, F));
        verbose.on(new SyncEvent.StoreAccess(Side.B, SyncEvent.StoreAccess.Operation.WRITE, F));
        verbose.on(new SyncEvent.StoreAccess(Side.B, SyncEvent.StoreAccess.Operation.CREATE_DIRECTORY,
                RelativePath.of("docs")));
        verbose.on(new SyncEvent.StoreAccess(Side.A, SyncEvent.StoreAccess.Operation.DELETE, F));
        verbose.on(new SyncEvent.StoreAccess(Side.A, SyncEvent.StoreAccess.Operation.SCAN, RelativePath.ROOT));

        assertEquals("""
                Synchronisation du profil p
                  A : file:///a/ (2 fichiers, 1 dossier, 1 octet)
                  B : file:///b/ (0 fichier, 0 dossier, 0 octet)
                Plan : 2 actions, dont 1 conflit sans réponse
                  · A : lecture de docs/f.txt
                  · B : écriture de docs/f.txt
                  · B : création du dossier docs/
                  · A : suppression de docs/f.txt
                  · A : parcours
                """, console.text());
    }

    @Test
    @DisplayName("création d'un profil : créé ou remplacé, avec ses réglages")
    void creation() {
        Profile profile = Profile.builder().name("p").sideA(URI.create("file:///a/")).sideB(URI.create("file:///b/"))
                .build();
        Profile withExclusions = Profile.builder().name("q").sideA(URI.create("file:///a/"))
                .sideB(URI.create("file:///b/")).exclude("*.tmp").exclude("/build").build();
        TextCreationView view = new TextCreationView(console.stream());

        view.created(profile, false);
        view.created(withExclusions, true);
        CreationView.SILENT.created(profile, true);
        StatusView.SILENT.render(profile);

        assertEquals("""
                Profil p créé, avec un registre vide.
                  A : file:///a/
                  B : file:///b/
                  Conflits : ask
                Profil q remplacé : son registre repart vide.
                  A : file:///a/
                  B : file:///b/
                  Exclusions : *.tmp, /build
                  Conflits : ask
                """, console.text());
    }

    private static SyncEvent.Started started(boolean dryRun) {
        return new SyncEvent.Started(new ProfileName("p"), SideLocation.of(URI.create("file:///a/")),
                SideLocation.of(URI.create("file:///b/")), dryRun, new Statistics(2, 1, 1), Statistics.ZERO);
    }

    private void done(fr.univrouen.filesync.domain.action.SyncAction action) {
        progress.on(new SyncEvent.ActionDone(new ActionResult.Success(action, CHANGE)));
    }
}
