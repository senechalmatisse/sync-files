package fr.univrouen.filesync.adapters.cli;

import fr.univrouen.filesync.adapters.view.CreationView;
import fr.univrouen.filesync.application.SyncFacade;
import fr.univrouen.filesync.application.usecase.CreateProfile;

import java.io.PrintStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Sous-commande {@code new-profile} : A et B sont des dossiers locaux, relatifs
 * au dossier courant ou absolus, ou des URI ({@code file:}, {@code https:}…).
 */
public final class NewProfileController implements Controller {

    /** Nom de la sous-commande. */
    public static final String NAME = "new-profile";

    /** Ligne d'usage, rappelée après une erreur. */
    public static final String USAGE = "Usage : new-profile [--exclude <motif>]... [--on-conflict <règle>] [--force] "
            + "<nom> <A> <B>";

    /** Aide complète. */
    public static final String HELP = USAGE + "\n"
            + "Crée le profil <nom> entre A et B, dossiers ou URI, avec un registre vide.\n"
            + "  --exclude <motif>      exclut les chemins qui correspondent à ce motif glob ; répétable\n"
            + "  --on-conflict <règle>  règle des conflits : ask (question, par défaut), newest, keep-both,\n"
            + "                         prefer-a, prefer-b ou skip\n"
            + "  --force                remplace un profil existant ; son registre repart vide\n"
            + "Codes retour : 0 profil enregistré, 1 saisie invalide, 2 échec d'écriture";

    /** URI absolue : un schéma d'au moins deux lettres, pour ne pas confondre avec C:\ sous Windows. */
    private static final Pattern ABSOLUTE_URI = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]+:.*");

    private static final String EXCLUDE = "--exclude";
    private static final String ON_CONFLICT = "--on-conflict";
    private static final String FORCE = "--force";

    private final SyncFacade facade;
    private final Path workingDirectory;
    private final CreationView view;
    private final PrintStream err;

    /**
     * Crée le contrôleur de {@code new-profile}.
     *
     * @param facade           la façade
     * @param workingDirectory dossier courant, base des chemins relatifs
     * @param view             la vue de la création
     * @param err              la sortie des erreurs
     */
    public NewProfileController(SyncFacade facade, Path workingDirectory, CreationView view, PrintStream err) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory");
        this.view = Objects.requireNonNull(view, "view");
        this.err = Objects.requireNonNull(err, "err");
    }

    @Override
    public ExitCode run(List<String> arguments) {
        return Errors.report(() -> {
            CommandLine line = CommandLine.parse(arguments, Set.of(FORCE), Set.of(EXCLUDE, ON_CONFLICT));
            List<String> given = line.positionals("nom du profil", "emplacement de A", "emplacement de B");
            CreateProfile.Request request = new CreateProfile.Request(given.get(0),
                    location(given.get(1), workingDirectory), location(given.get(2), workingDirectory),
                    line.all(EXCLUDE), line.conflictPolicy(ON_CONFLICT), line.has(FORCE));
            CreateProfile.Outcome outcome = facade.createProfile(request);
            view.created(outcome.profile(), outcome.replaced());
            return ExitCode.OK;
        }, err, USAGE, NAME);
    }

    /**
     * @param argument         un dossier local ou une URI absolue, tel que tapé
     * @param workingDirectory base d'un chemin relatif
     * @return l'URI du côté
     * @throws IllegalArgumentException si l'argument n'est ni un chemin ni une URI valides
     */
    static URI location(String argument, Path workingDirectory) {
        if (ABSOLUTE_URI.matcher(argument).matches()) {
            try {
                return new URI(argument);
            } catch (URISyntaxException e) {
                throw new IllegalArgumentException("Emplacement invalide : « " + argument + " » (" + e.getReason() + ")", e);
            }
        }
        try {
            return workingDirectory.resolve(argument).toAbsolutePath().normalize().toUri();
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Chemin invalide : « " + argument + " » (" + e.getReason() + ")", e);
        }
    }
}
