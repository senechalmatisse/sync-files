package fr.univrouen.filesync.adapters.storage;

import fr.univrouen.filesync.domain.port.ProfileAlreadyExistsException;
import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Dépôt des profils dans des fichiers {@code <nom>.sync} : un
 * fichier par profil, qui contient aussi son registre. Recréer un profil repart donc d'un registre
 * vide, par construction.
 *
 * <p>Le dossier est le dossier d'état ({@code FILESYNC_HOME}, ou le répertoire courant),
 * choisi par la racine de composition. Les écritures sont atomiques et la lecture refuse
 * tout fichier non conforme à {@code sync.dtd} ou qui demande une ressource externe.</p>
 */
public final class SyncFileRepository extends AbstractFileRepository<ProfileName, Profile>
        implements ProfileRepository {

    /** Extension des fichiers de profil. */
    public static final String EXTENSION = ".sync";

    private final ProfileXmlMapper mapper = new ProfileXmlMapper();

    /**
     * Crée le dépôt des fichiers {@code <nom>.sync} d'un dossier d'état.
     *
     * @param directory dossier d'état, créé au premier enregistrement s'il n'existe pas
     */
    public SyncFileRepository(Path directory) {
        super(directory);
    }

    @Override
    public boolean exists(ProfileName name) {
        return contains(name);
    }

    @Override
    public void create(Profile profile) throws IOException {
        try {
            storeNew(profile.name(), profile);
        } catch (FileAlreadyExistsException e) {
            throw new ProfileAlreadyExistsException(profile.name());
        }
    }

    @Override
    public Optional<Profile> find(ProfileName name) throws IOException {
        Optional<Profile> found = load(name);
        if (found.isPresent() && !found.get().name().equals(name)) {
            throw new IOException(fileOf(name) + " contient le profil « " + found.get().name()
                    + " » et non « " + name + " » : renommer le fichier ou corriger l'élément name");
        }
        return found;
    }

    @Override
    public void save(Profile profile) throws IOException {
        store(profile.name(), profile);
    }

    @Override
    protected String fileName(ProfileName name) {
        return Objects.requireNonNull(name, "name").value() + EXTENSION;
    }

    @Override
    protected void write(Profile profile, OutputStream out) throws IOException {
        mapper.write(profile, out);
    }

    @Override
    protected Profile read(InputStream in, Path file) throws IOException {
        return mapper.read(in, file.toString());
    }
}
