package fr.univrouen.filesync.adapters.storage;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Dépôt de valeurs rangées chacune dans un fichier d'un même dossier. Les
 * algorithmes sont fixés ici ; une sous-classe ne fournit que le nom du fichier d'une clé et le
 * format, par les méthodes {@link #fileName}, {@link #write} et {@link #read}.
 *
 * <p>Écriture atomique : le contenu complet est écrit dans un fichier
 * temporaire du même dossier, forcé sur le disque, puis mis en place d'un seul geste. Une
 * interruption laisse donc l'ancien fichier ou le nouveau, jamais un fichier tronqué ; au pire,
 * un fichier temporaire {@code .<nom>.<aléa>.tmp}, que la lecture ignore.</p>
 *
 * @param <K> type de la clé, qui désigne un fichier
 * @param <V> type des valeurs enregistrées
 */
public abstract class AbstractFileRepository<K, V> {

    private static final String TEMPORARY_SUFFIX = ".tmp";

    private final Path directory;

    /**
     * Crée un dépôt rangé dans un dossier.
     *
     * @param directory dossier des fichiers, créé à la première écriture s'il n'existe pas
     */
    protected AbstractFileRepository(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
    }

    /**
     * Rend le dossier des fichiers.
     *
     * @return le dossier des fichiers
     */
    public final Path directory() {
        return directory;
    }

    /**
     * Rend le fichier d'une clé.
     *
     * @param key une clé
     * @return le fichier de cette clé, toujours directement dans {@link #directory()}
     * @throws IllegalArgumentException si le nom de fichier sortirait du dossier
     */
    public final Path fileOf(K key) {
        String name = fileName(key);
        Path file = directory.resolve(name).normalize();
        if (!directory.equals(file.getParent()) || !file.getFileName().toString().equals(name)) {
            throw new IllegalArgumentException("Nom de fichier hors du dossier " + directory + " : " + name);
        }
        return file;
    }

    // algorithmes fixés

    /**
     * Indique si le fichier d'une clé existe.
     *
     * @param key une clé
     * @return {@code true} si son fichier existe
     */
    protected final boolean contains(K key) {
        return Files.exists(fileOf(key));
    }

    /**
     * Lit l'objet rangé sous une clé.
     *
     * @param key une clé
     * @return la valeur lue, vide si son fichier n'existe pas
     * @throws IOException si le fichier existe mais ne peut pas être lu ou décodé
     */
    protected final Optional<V> load(K key) throws IOException {
        Path file = fileOf(key);
        InputStream input;
        try {
            input = Files.newInputStream(file, READ);
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
        try (input) {
            return Optional.of(read(input, file));
        }
    }

    /**
     * Crée ou remplace le fichier d'une clé, de façon atomique.
     *
     * @param key   une clé
     * @param value la valeur à enregistrer
     * @throws IOException si l'écriture échoue ; l'ancien fichier est alors intact
     */
    protected final void store(K key, V value) throws IOException {
        Path target = fileOf(key);
        Path temporary = writeTemporary(target, value);
        try {
            try {
                Files.move(temporary, target, ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        forceDirectory();
    }

    /**
     * Crée le fichier d'une clé, sans jamais remplacer un fichier existant, même si un autre
     * processus le crée au même moment.
     *
     * @param key   une clé
     * @param value la valeur à enregistrer
     * @throws FileAlreadyExistsException si le fichier existe déjà ; il est alors intact
     * @throws IOException                si l'écriture échoue
     */
    protected final void storeNew(K key, V value) throws IOException {
        Path target = fileOf(key);
        if (Files.exists(target)) {
            throw new FileAlreadyExistsException(target.toString());
        }
        Path temporary = writeTemporary(target, value);
        try {
            try {
                // un lien physique échoue si la cible existe : création sans écrasement possible
                Files.createLink(target, temporary);
            } catch (FileAlreadyExistsException e) {
                throw e;
            } catch (UnsupportedOperationException | IOException e) {
                // système de fichiers sans liens physiques : déplacement qui refuse une cible existante
                Files.move(temporary, target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        forceDirectory();
    }

    // méthodes des sous-classes

    /**
     * Donne le nom du fichier d'une clé : l'étape propre à chaque dépôt.
     *
     * @param key une clé
     * @return le nom du fichier de cette clé, sans dossier
     */
    protected abstract String fileName(K key);

    /**
     * Encode une valeur.
     *
     * @param value la valeur
     * @param out   le flux du fichier temporaire, à ne pas fermer
     * @throws IOException si l'encodage échoue
     */
    protected abstract void write(V value, OutputStream out) throws IOException;

    /**
     * Décode une valeur.
     *
     * @param in   le contenu du fichier
     * @param file le fichier lu, pour les messages d'erreur
     * @return la valeur
     * @throws IOException si le contenu est invalide
     */
    protected abstract V read(InputStream in, Path file) throws IOException;

    // outils

    /** Écrit la valeur entière dans un fichier temporaire du dossier, forcé sur le disque. */
    private Path writeTemporary(Path target, V value) throws IOException {
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "." + target.getFileName() + ".", TEMPORARY_SUFFIX);
        try (FileChannel channel = FileChannel.open(temporary, WRITE);
             OutputStream out = new BufferedOutputStream(Channels.newOutputStream(channel))) {
            write(value, out);
            out.flush();
            channel.force(true);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(temporary);
            throw e;
        }
        return temporary;
    }

    /**
     * Force sur le disque l'entrée du dossier qui vient de changer. Windows et certains systèmes
     * de fichiers refusent d'ouvrir un dossier : la mise en place reste alors atomique, seule sa
     * durabilité en cas de coupure de courant dépend du système.
     */
    private void forceDirectory() {
        try (FileChannel channel = FileChannel.open(directory, READ)) {
            channel.force(true);
        } catch (IOException e) {
            // garantie de durabilité supplémentaire, indisponible ici : voir la Javadoc
        }
    }
}
