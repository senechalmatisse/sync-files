package fr.univrouen.filesync.adapters.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.adapters.view.StatusView;
import fr.univrouen.filesync.adapters.view.TextCreationView;
import fr.univrouen.filesync.adapters.view.TextStatusView;
import fr.univrouen.filesync.application.SyncFacade;
import fr.univrouen.filesync.application.usecase.CreateProfile;
import fr.univrouen.filesync.application.usecase.ShowStatus;
import fr.univrouen.filesync.application.usecase.Synchronize;
import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.testsupport.Console;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;
import fr.univrouen.filesync.testsupport.InMemoryProfileRepository;
import fr.univrouen.filesync.testsupport.InMemoryReplicaFactory;
import fr.univrouen.filesync.application.store.RetryPolicy;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Contrôleurs des trois sous-commandes : arguments, options, vues et codes retour.
 */
@DisplayName("Contrôleurs : arguments, options et codes retour")
class ControllersTest {

    private static final Instant T1 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-01-02T10:00:00Z");
    private static final String A = "mem:///A/";
    private static final String B = "mem:///B/";

    private final InMemoryReplicaFactory sides = new InMemoryReplicaFactory();
    private final InMemoryFileStore a = sides.side("A");
    private final InMemoryFileStore b = sides.side("B");
    private final InMemoryProfileRepository profiles = new InMemoryProfileRepository();
    private final Console out = new Console();
    private final Console err = new Console();
    private final SyncFacade facade;

    ControllersTest() {
        sides.side("C");
        ReplicaFactories factories = ReplicaFactories.of(sides);
        facade = new SyncFacade(new CreateProfile(profiles, factories),
                new Synchronize(profiles, factories, _ -> Optional.empty(), _ -> { },
                        Clock.fixed(T2, ZoneOffset.UTC), RetryPolicy.NONE),
                new ShowStatus(profiles));
    }

    @Test
    @DisplayName("ExitCode : 0 réussi, 1 saisie invalide, 2 échec, 3 conflits non résolus")
    void exitCodes() {
        assertEquals(List.of(0, 1, 2, 3), List.of(ExitCode.OK.code(), ExitCode.INVALID_INPUT.code(),
                ExitCode.FAILURE.code(), ExitCode.UNRESOLVED_CONFLICTS.code()));
    }

    @Test
    @DisplayName("new-profile : crée le profil et le confie à la vue, puis refuse de l'écraser")
    void newProfile() {
        assertEquals(ExitCode.OK, newProfile("p", A, B));
        assertEquals("Profil p créé, avec un registre vide.\n  A : mem:///A/\n  B : mem:///B/\n  Conflits : ask\n",
                out.text());

        assertEquals(ExitCode.INVALID_INPUT, newProfile("p", A, B));
        assertEquals("Erreur : Le profil p existe déjà\n", err.text().lines().findFirst().orElse("") + "\n");
    }

    @Test
    @DisplayName("new-profile : --exclude répétable, --on-conflict, --force qui remplace le profil")
    void newProfileOptions() {
        newProfile("p", A, B);
        a.file("f.txt", "f", T1);
        sync("p");

        assertEquals(ExitCode.OK, newProfile("--exclude", "*.tmp", "--exclude=/build", "--on-conflict", "newest",
                "--force", "p", A, "mem:///C/"));

        Profile replaced = profiles.find(new fr.univrouen.filesync.domain.profile.ProfileName("p")).orElseThrow();
        assertEquals(List.of("*.tmp", "/build"), replaced.settings().exclusions());
        assertEquals(ConflictPolicy.NEWEST, replaced.settings().conflictPolicy());
        assertEquals(URI.create("mem:///C/"), replaced.sideB().uri());
        assertTrue(replaced.registry().isEmpty(), "le registre de l'ancien profil a été gardé");
        assertTrue(out.text().contains("Profil p remplacé : son registre repart vide.\n"), out.text());
        assertTrue(out.text().contains("  Exclusions : *.tmp, /build\n"), out.text());
    }

    @Test
    @DisplayName("new-profile : --force sur un nom libre crée le profil, sans parler de remplacement")
    void forceOnAFreeName() {
        assertEquals(ExitCode.OK, newProfile("--force", "p", A, B));

        assertTrue(out.text().startsWith("Profil p créé"), out.text());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidProfiles")
    @DisplayName("new-profile : saisie invalide, code 1, rien n'est enregistré")
    void newProfileRefuses(String label, List<String> arguments, String expected) {
        assertEquals(ExitCode.INVALID_INPUT, controller().run(arguments));

        assertTrue(err.text().startsWith("Erreur : " + expected), err.text());
        assertEquals(0, profiles.size());
    }

    static List<Arguments> invalidProfiles() {
        return List.of(
                Arguments.of("deux arguments", List.of("p", A), "Emplacement de B manquant"),
                Arguments.of("quatre arguments", List.of("p", A, B, "C"), "Argument inattendu : C"),
                Arguments.of("option inconnue", List.of("--vite", "p", A, B), "Option inconnue : --vite"),
                Arguments.of("valeur manquante", List.of("p", A, B, "--exclude"), "L'option --exclude attend une valeur"),
                Arguments.of("règle inconnue", List.of("--on-conflict=hasard", "p", A, B), "Politique de conflit inconnue"),
                Arguments.of("règle deux fois", List.of("--on-conflict=newest", "--on-conflict=skip", "p", A, B),
                        "L'option --on-conflict est donnée plusieurs fois"),
                Arguments.of("--force=oui", List.of("--force=oui", "p", A, B), "L'option --force ne prend pas de valeur"),
                Arguments.of("nom invalide", List.of("../p", A, B), "Profil invalide"),
                Arguments.of("côté absent", List.of("p", A, "mem:///absent/"), "Côté B inaccessible"),
                Arguments.of("type de côté inconnu", List.of("p", A, "ftp://hote/b/"), "Type de côté non pris en charge"),
                Arguments.of("URI mal formée", List.of("p", A, "http://hote/a b"), "Emplacement invalide"),
                Arguments.of("même côté deux fois", List.of("p", A, A), "Profil invalide"));
    }

    @Test
    @DisplayName("une erreur d'usage rappelle l'usage et l'aide")
    void usageErrorsRecallTheUsage() {
        controller().run(List.of("p"));

        List<String> lines = err.text().lines().toList();
        assertEquals(List.of("Erreur : Emplacement de A manquant", NewProfileController.USAGE, "Aide : new-profile --help"),
                lines);
    }

    @Test
    @DisplayName("« -- » termine les options : un nom qui commence par un tiret reste un argument")
    void doubleDashEndsOptions() {
        assertEquals(ExitCode.OK, newProfile("--", "-p", A, B));

        assertTrue(out.text().startsWith("Profil -p créé"), out.text());
    }

    @Test
    @DisplayName("un emplacement sans schéma est un chemin, relatif au dossier courant")
    void locations() {
        Path root = Path.of("").toAbsolutePath().getRoot();   // « / », ou « C:\ » sous Windows
        String rootUri = root.toUri().toString();              // « file:/// », ou « file:///C:/ »
        Path cwd = root.resolve("travail").resolve("projet");

        assertEquals(URI.create(rootUri + "travail/projet/A"), NewProfileController.location("A", cwd));
        assertEquals(URI.create(rootUri + "travail/B"), NewProfileController.location("../B", cwd));
        assertEquals(URI.create(rootUri + "abs/C"), NewProfileController.location("/abs/C", cwd));
        assertEquals(URI.create("https://serveur/dav/"), NewProfileController.location("https://serveur/dav/", cwd));
        assertThrows(IllegalArgumentException.class, () -> NewProfileController.location("http://a b/", cwd));
    }

    @Test
    @DisplayName("sync : 0 si tout est fait, 3 s'il reste un conflit, 2 si une action échoue")
    void syncExitCodes() {
        a.file("f.txt", "f", T1);
        newProfile("p", A, B);
        assertEquals(ExitCode.OK, sync("p"));

        a.file("f.txt", "version A", T2);
        b.file("f.txt", "version B", T2.plusSeconds(1));
        assertEquals(ExitCode.UNRESOLVED_CONFLICTS, sync("p"));
        assertEquals(ExitCode.OK, sync("p", "--on-conflict", "prefer-a"));
        assertEquals(Optional.of("version A"), b.content("f.txt"));

        a.file("g.txt", "g", T1);
        b.failOn("g.txt");
        assertEquals(ExitCode.FAILURE, sync("p"));
    }

    @Test
    @DisplayName("sync : le garde-fou donne le code 2 et indique --force")
    void syncGuard() {
        a.file("f.txt", "f", T1);
        newProfile("p", A, B);
        sync("p");
        b.remove("f.txt");

        assertEquals(ExitCode.FAILURE, sync("p"));
        assertTrue(err.text().contains("--force"), err.text());
        assertEquals(ExitCode.OK, sync("p", "--dry-run"));
        assertTrue(a.exists("f.txt"));
        assertEquals(ExitCode.OK, sync("--force", "p"));
        assertFalse(a.exists("f.txt"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSyncs")
    @DisplayName("sync : saisie invalide, code 1")
    void syncRefuses(String label, List<String> arguments, String expected) {
        newProfile("p", A, B);

        assertEquals(ExitCode.INVALID_INPUT, new SyncController(facade, err.stream()).run(arguments));
        assertTrue(err.text().startsWith("Erreur : " + expected), err.text());
    }

    static List<Arguments> invalidSyncs() {
        return List.of(
                Arguments.of("sans nom", List.of(), "Nom de profil manquant"),
                Arguments.of("deux noms", List.of("p", "p"), "Argument inattendu : p"),
                Arguments.of("option inconnue", List.of("p", "--vite"), "Option inconnue : --vite"),
                Arguments.of("politique inconnue", List.of("p", "--on-conflict=hasard"), "Politique de conflit inconnue"),
                Arguments.of("profil inconnu", List.of("q"), "Profil inconnu"));
    }

    @Test
    @DisplayName("syncstat : la vue du format choisi, texte par défaut")
    void statusFormats() {
        newProfile("p", A, B);
        List<String> rendered = new ArrayList<>();
        StatusController status = new StatusController(facade, Map.of(
                "text", profile -> rendered.add("texte " + profile.name()),
                "json", profile -> rendered.add("json " + profile.name())), err.stream());

        assertEquals(ExitCode.OK, status.run(List.of("p")));
        assertEquals(ExitCode.OK, status.run(List.of("--format", "json", "p")));
        assertEquals(ExitCode.INVALID_INPUT, status.run(List.of("--format=xml", "p")));

        assertEquals(List.of("texte p", "json p"), rendered);
        assertTrue(err.text().startsWith("Erreur : Format inconnu : « xml » (attendu : json, text)"), err.text());
    }

    @Test
    @DisplayName("syncstat : affiche le registre, code 1 sans nom ou pour un profil inconnu")
    void status() {
        a.file("f.txt", "f", T1);
        newProfile("p", A, B);
        sync("p");
        StatusController status = new StatusController(facade,
                Map.of("text", new TextStatusView(out.stream(), ZoneOffset.UTC)), err.stream());

        assertEquals(ExitCode.OK, status.run(List.of("p")));
        assertTrue(out.text().contains("Registre : 1 entrée\n  f.txt  (A : 2026-01-01 10:00:00"), out.text());
        assertEquals(ExitCode.INVALID_INPUT, status.run(List.of()));
        assertEquals(ExitCode.INVALID_INPUT, status.run(List.of("q")));
        assertTrue(err.text().contains("Profil inconnu"), err.text());
        assertThrows(IllegalArgumentException.class,
                () -> new StatusController(facade, Map.of("json", StatusView.SILENT), err.stream()));
    }

    @Test
    @DisplayName("une erreur imprévue n'est pas traduite par le contrôleur : le routeur s'en charge")
    void unexpectedErrorsPropagate() {
        NewProfileController broken = new NewProfileController(facade, Path.of("/travail"),
                (_, _) -> {
                    throw new IllegalStateException("vue cassée");
                }, err.stream());
        assertEquals(ExitCode.FAILURE, broken.run(List.of("p", A, B)), "erreur d'état prévue : code 2");

        NewProfileController defective = new NewProfileController(facade, Path.of("/travail"),
                (_, _) -> {
                    throw new NullPointerException("défaut du programme");
                }, err.stream());
        assertThrows(NullPointerException.class, () -> defective.run(List.of("--force", "p", A, B)));
        assertEquals("f", RelativePath.printable("f"));
    }

    private NewProfileController controller() {
        return new NewProfileController(facade, Path.of("/travail"), new TextCreationView(out.stream()), err.stream());
    }

    private ExitCode newProfile(String... arguments) {
        return controller().run(List.of(arguments));
    }

    private ExitCode sync(String... arguments) {
        return new SyncController(facade, err.stream()).run(List.of(arguments));
    }
}
