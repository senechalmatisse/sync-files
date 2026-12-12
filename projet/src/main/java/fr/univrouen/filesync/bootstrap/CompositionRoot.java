package fr.univrouen.filesync.bootstrap;

import fr.univrouen.filesync.adapters.cli.CliRouter;
import fr.univrouen.filesync.adapters.cli.Controller;
import fr.univrouen.filesync.adapters.cli.GlobalOptions;
import fr.univrouen.filesync.adapters.cli.NewProfileController;
import fr.univrouen.filesync.adapters.cli.Route;
import fr.univrouen.filesync.adapters.cli.StatusController;
import fr.univrouen.filesync.adapters.cli.SyncController;
import fr.univrouen.filesync.adapters.console.InteractiveConflictStrategy;
import fr.univrouen.filesync.adapters.console.PasswordPrompt;
import fr.univrouen.filesync.adapters.replica.local.LocalReplicaFactory;
import fr.univrouen.filesync.adapters.replica.webdav.CredentialsSource;
import fr.univrouen.filesync.adapters.replica.webdav.WebDavReplicaFactory;
import fr.univrouen.filesync.adapters.storage.SyncFileRepository;
import fr.univrouen.filesync.adapters.view.ConsoleProgressView;
import fr.univrouen.filesync.adapters.view.CreationView;
import fr.univrouen.filesync.adapters.view.JsonStatusView;
import fr.univrouen.filesync.adapters.view.StatusView;
import fr.univrouen.filesync.adapters.view.TextCreationView;
import fr.univrouen.filesync.adapters.view.TextStatusView;
import fr.univrouen.filesync.application.SyncFacade;
import fr.univrouen.filesync.application.event.SilentListener;
import fr.univrouen.filesync.application.event.SyncListener;
import fr.univrouen.filesync.application.store.RetryPolicy;
import fr.univrouen.filesync.application.usecase.CreateProfile;
import fr.univrouen.filesync.application.usecase.ShowStatus;
import fr.univrouen.filesync.application.usecase.Synchronize;
import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.port.ReplicaFactories;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Racine de composition : crée chaque service une fois et l'injecte. Rien d'autre ne crée de
 * dépôt, de fabrique, de vue ni de console ; aucun état global.
 *
 * <p>Le routeur lui demande le contrôleur d'une sous-commande pour les options communes lues :
 * c'est ici que {@code --quiet} et {@code --verbose} choisissent les vues.</p>
 *
 * <p>Le dossier d'état, où vivent les fichiers {@code <nom>.sync}, est désigné par la variable
 * {@code FILESYNC_HOME}, ou à défaut le dossier courant.</p>
 *
 * <p>Deux types de côtés : un dossier local ({@code file:}) et une collection WebDAV
 * ({@code http:}, {@code https:}). Les identifiants WebDAV viennent de l'environnement
 * ({@code FILESYNC_WEBDAV_USER}, {@code FILESYNC_WEBDAV_PASSWORD}) ou, pour un vrai programme
 * lancé dans un terminal, d'une invite masquée après un refus 401. Les opérations sur les côtés sont
 * reprises 3 fois en cas d'échec passager.</p>
 */
public final class CompositionRoot {

    /** Variable d'environnement qui désigne le dossier d'état. */
    public static final String STATE_VARIABLE = "FILESYNC_HOME";

    private final ProfileRepository profiles;
    private final ReplicaFactories factories;
    private final InteractiveConflictStrategy ask;
    private final Path workingDirectory;
    private final PrintStream out;
    private final PrintStream err;
    private final Clock clock;

    private CompositionRoot(ProfileRepository profiles, ReplicaFactories factories, InteractiveConflictStrategy ask,
                            Path workingDirectory, PrintStream out, PrintStream err, Clock clock) {
        this.profiles = profiles;
        this.factories = factories;
        this.ask = ask;
        this.workingDirectory = workingDirectory;
        this.out = out;
        this.err = err;
        this.clock = clock;
    }

    /**
     * Assemble un vrai programme : environnement, dossier courant, console et horloge du système.
     *
     * @return l'assemblage d'un vrai programme : environnement, dossier courant, console et horloge du système
     */
    public static CompositionRoot standard() {
        PasswordPrompt prompt = PasswordPrompt.of(System.console());
        return create(System.getenv(), Path.of("").toAbsolutePath(), System.in, System.out, System.err,
                Clock.systemDefaultZone(), location -> prompt.ask(location.toString()));
    }

    /**
     * Assemble l'application avec un environnement, des flux et une horloge donnés.
     *
     * @param environment      variables d'environnement
     * @param workingDirectory dossier courant
     * @param in               entrée des réponses aux questions de conflit
     * @param out              sortie
     * @param err              sortie des erreurs
     * @param clock            horloge et fuseau
     * @return l'assemblage complet, sans invite d'identifiants : seul l'environnement en fournit
     */
    public static CompositionRoot of(Map<String, String> environment, Path workingDirectory, InputStream in,
                                     PrintStream out, PrintStream err, Clock clock) {
        return create(environment, workingDirectory, in, out, err, clock, CredentialsSource.NONE);
    }

    private static CompositionRoot create(Map<String, String> environment, Path workingDirectory, InputStream in,
                                          PrintStream out, PrintStream err, Clock clock, CredentialsSource prompt) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        Objects.requireNonNull(clock, "clock");
        ProfileRepository profiles = new SyncFileRepository(stateDirectory(environment, workingDirectory));
        ReplicaFactories factories = ReplicaFactories.of(new LocalReplicaFactory(),
                new WebDavReplicaFactory(CredentialsSource.fromEnvironment(environment), prompt,
                        WebDavReplicaFactory.Timeouts.STANDARD));
        InteractiveConflictStrategy ask =
                new InteractiveConflictStrategy(new InputStreamReader(in, Charset.defaultCharset()), out, clock.getZone());
        return new CompositionRoot(profiles, factories, ask, workingDirectory, out, err, clock);
    }

    /**
     * @param environment      variables d'environnement
     * @param workingDirectory dossier courant
     * @return {@code FILESYNC_HOME}, relatif au dossier courant, ou le dossier courant
     */
    static Path stateDirectory(Map<String, String> environment, Path workingDirectory) {
        String home = environment.get(STATE_VARIABLE);
        return home == null || home.isBlank() ? workingDirectory : workingDirectory.resolve(home).normalize();
    }

    /**
     * Rend le routeur des sous-commandes.
     *
     * @return le routeur des trois sous-commandes du sujet
     */
    public CliRouter router() {
        return new CliRouter(List.of(
                new Route(NewProfileController.NAME, "crée un profil entre deux dossiers", NewProfileController.HELP,
                        this::newProfile),
                new Route(SyncController.NAME, "synchronise les deux côtés d'un profil", SyncController.HELP,
                        this::sync),
                new Route(StatusController.NAME, "affiche un profil et son registre", StatusController.HELP,
                        this::status)),
                out, err);
    }

    private SyncFacade facade(SyncListener progress) {
        return new SyncFacade(
                new CreateProfile(profiles, factories),
                new Synchronize(profiles, factories, ask, progress, clock, RetryPolicy.standard()),
                new ShowStatus(profiles));
    }

    private Controller newProfile(GlobalOptions options) {
        CreationView view = options.quiet() ? CreationView.SILENT : new TextCreationView(out);
        return new NewProfileController(facade(SilentListener.INSTANCE), workingDirectory, view, err);
    }

    private Controller sync(GlobalOptions options) {
        SyncListener progress = options.quiet() ? SilentListener.INSTANCE
                : options.verbose() ? ConsoleProgressView.verbose(out) : ConsoleProgressView.normal(out);
        return new SyncController(facade(progress), err);
    }

    private Controller status(GlobalOptions options) {
        Map<String, StatusView> views = options.quiet()
                ? Map.of("text", StatusView.SILENT, "json", StatusView.SILENT)
                : Map.of("text", new TextStatusView(out, clock.getZone()), "json", new JsonStatusView(out));
        return new StatusController(facade(SilentListener.INSTANCE), views, err);
    }
}
