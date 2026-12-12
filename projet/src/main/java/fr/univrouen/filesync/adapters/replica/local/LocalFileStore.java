package fr.univrouen.filesync.adapters.replica.local;

import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;

import org.jetbrains.annotations.NotNull;

/**
 * Côté local : un dossier du système de fichiers (Adapter du port {@link FileStore} vers
 * {@code java.nio.file}).
 *
 * <ul>
 *   <li>Le parcours est récursif et ne suit aucun lien symbolique : liens, tubes et
 *       périphériques sont ignorés. Un dossier illisible fait échouer tout le parcours, pour qu'un
 *       fichier invisible ne passe jamais pour supprimé.</li>
 *   <li>Toute opération reste sous la racine : un nom qui ne désigne pas un seul élément
 *       sur ce système, ou un dossier intermédiaire qui est un lien symbolique, est refusé.</li>
 *   <li>Une écriture passe par un fichier temporaire {@code .filesync-<aléa>.tmp} du même dossier,
 *       daté comme l'original puis mis en place d'un seul geste : en cas
 *       d'échec, l'ancien fichier est intact. Les droits d'un fichier remplacé sont conservés.</li>
 * </ul>
 */
public final class LocalFileStore implements FileStore {

    /** Préfixe des fichiers temporaires d'écriture, que le parcours ignore. */
    static final String TEMPORARY_PREFIX = ".filesync-";

    /** Suffixe des fichiers temporaires d'écriture. */
    static final String TEMPORARY_SUFFIX = ".tmp";

    private final Path root;
    private final boolean posix;

    /**
     * Ouvre un dossier local comme côté.
     *
     * @param root dossier racine du côté ; s'il passe par des liens symboliques, la racine retenue
     *             est le dossier réel
     * @throws IOException si le dossier n'existe pas ou n'en est pas un
     */
    public LocalFileStore(Path root) throws IOException {
        Path real = root.toRealPath();
        if (!Files.isDirectory(real)) {
            throw new FileSystemException(root.toString(), null, "n'est pas un dossier");
        }
        this.root = real;
        this.posix = real.getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    /**
     * Rend le dossier racine réel du côté.
     *
     * @return le dossier racine réel du côté
     */
    public Path root() {
        return root;
    }

    // port FileStore

    @Override
    public DirectoryEntry scan(PathSpecification excluded) throws IOException {
        TreeBuilder builder = new TreeBuilder(Objects.requireNonNull(excluded, "excluded"));
        Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), Integer.MAX_VALUE, builder);
        return builder.result();
    }

    @Override
    public InputStream read(RelativePath path) throws IOException {
        Path file = resolve(path);
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(file.toString(), null, "fichier absent");
        }
        return Files.newInputStream(file, NOFOLLOW_LINKS);
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
        Path target = resolve(path);
        Path parent = target.getParent();
        if (!Files.isDirectory(parent, NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(parent.toString(), null, "dossier parent absent");
        }
        if (Files.isSymbolicLink(target)) {
            throw new FileSystemException(target.toString(), null, "lien symbolique : il n'est pas remplacé");
        }
        if (Files.isDirectory(target, NOFOLLOW_LINKS)) {
            throw new FileSystemException(target.toString(), null, "un dossier occupe déjà ce chemin");
        }
        Path temporary = parent.resolve(TEMPORARY_PREFIX + UUID.randomUUID() + TEMPORARY_SUFFIX);
        try {
            copy(content, temporary, path);
            keepPermissions(target, temporary);
            Files.setLastModifiedTime(temporary, FileTime.from(lastModified));
            try {
                Files.move(temporary, target, ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return Files.getLastModifiedTime(target, NOFOLLOW_LINKS).toInstant();
    }

    @Override
    public void delete(RelativePath path) throws IOException {
        Path target = resolve(path);
        if (Files.isSymbolicLink(target)) {
            throw new FileSystemException(target.toString(), null, "lien symbolique : il n'est pas supprimé");
        }
        if (Files.isDirectory(target, NOFOLLOW_LINKS)) {
            deleteTemporaries(target);
        }
        try {
            Files.deleteIfExists(target);
        } catch (DirectoryNotEmptyException e) {
            throw new FileSystemException(target.toString(), null, "dossier non vide : il n'est pas supprimé");
        }
    }

    @Override
    public void createDirectory(RelativePath path) throws IOException {
        Path target = resolve(path);
        try {
            Files.createDirectory(target);
        } catch (FileAlreadyExistsException e) {
            if (!Files.isDirectory(target, NOFOLLOW_LINKS)) {
                throw new FileSystemException(target.toString(), null, "un fichier occupe déjà ce chemin");
            }
        } catch (NoSuchFileException e) {
            throw new NoSuchFileException(target.getParent().toString(), null, "dossier parent absent");
        }
    }

    @Override
    public String toString() {
        return "LocalFileStore[" + root + "]";
    }

    // chemins

    /**
     * @return le chemin local d'un chemin relatif, toujours sous la racine
     * @throws IllegalArgumentException pour la racine elle-même
     * @throws IOException              si un nom ne désigne pas un seul élément sur ce système, ou si
     *                                  un dossier intermédiaire est un lien symbolique
     */
    private Path resolve(RelativePath path) throws IOException {
        if (path.isRoot()) {
            throw new IllegalArgumentException("La racine d'un côté n'est ni lue, ni écrite, ni supprimée");
        }
        Path current = getCurrent(path);
        for (Path directory = current.getParent(); !directory.equals(root); directory = directory.getParent()) {
            if (Files.isSymbolicLink(directory)) {
                throw new FileSystemException(directory.toString(), null, "lien symbolique : refusé");
            }
        }
        return current;
    }

    private Path getCurrent(RelativePath path) throws FileSystemException {
        Path current = root;
        for (String segment : path.segments()) {
            Path next;
            try {
                next = current.resolve(segment);
            } catch (InvalidPathException e) {
                throw new FileSystemException(path.value(), null, "nom non pris en charge par ce système");
            }
            if (!current.equals(next.getParent()) || !segment.equals(next.getFileName().toString())) {
                throw new FileSystemException(path.value(), null, "nom non pris en charge par ce système");
            }
            current = next;
        }
        return current;
    }

    /** @return le chemin relatif d'un élément trouvé sous la racine */
    private RelativePath relative(Path path) throws IOException {
        StringJoiner joiner = new StringJoiner("/");
        for (Path name : root.relativize(path)) {
            joiner.add(name.toString());
        }
        try {
            return RelativePath.of(joiner.toString());
        } catch (IllegalArgumentException e) {
            throw new IOException("Fichier non synchronisable dans " + root + " : " + e.getMessage()
                    + " ; renommez-le pour reprendre la synchronisation", e);
        }
    }

    private static boolean isTemporary(Path path) {
        String name = path.getFileName().toString();
        return name.startsWith(TEMPORARY_PREFIX) && name.endsWith(TEMPORARY_SUFFIX);
    }

    // écriture

    private static void copy(FileContent content, Path temporary, RelativePath path) throws IOException {
        long copied;
        try (InputStream in = content.open();
             FileChannel channel = FileChannel.open(temporary, CREATE_NEW, WRITE);
             OutputStream out = Channels.newOutputStream(channel)) {
            copied = in.transferTo(out);
            channel.force(true);
        }
        if (copied != content.size()) {
            throw new IOException("Copie de " + path + " incomplète : " + copied + " octets lus au lieu de "
                    + content.size());
        }
    }

    /**
     * Conserve les droits POSIX d'un fichier remplacé ; un nouveau fichier reçoit les droits par
     * défaut. Sur un système qui n'applique pas ces droits (FAT, certains partages réseau), le
     * fichier garde les droits par défaut : seuls le contenu et la date sont synchronisés.
     */
    private void keepPermissions(Path replaced, Path temporary) {
        if (!posix || !Files.isRegularFile(replaced, NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Files.setPosixFilePermissions(temporary, Files.getPosixFilePermissions(replaced, NOFOLLOW_LINKS));
        } catch (IOException | UnsupportedOperationException e) {
            // droits non applicables sur ce système de fichiers : voir la Javadoc
        }
    }

    /** Retire les fichiers temporaires laissés par une écriture interrompue, invisibles au parcours. */
    private static void deleteTemporaries(Path directory) throws IOException {
        try (DirectoryStream<Path> temporaries = Files.newDirectoryStream(directory,
                entry -> isTemporary(entry) && Files.isRegularFile(entry, NOFOLLOW_LINKS))) {
            for (Path temporary : temporaries) {
                Files.deleteIfExists(temporary);
            }
        }
    }

    // parcours

    /** Construit l'arborescence au fil du parcours : une liste d'enfants par dossier ouvert. */
    private final class TreeBuilder implements FileVisitor<Path> {

        private final PathSpecification excluded;
        private final Deque<List<FileNode>> openDirectories = new ArrayDeque<>();
        private DirectoryEntry result;

        TreeBuilder(PathSpecification excluded) {
            this.excluded = excluded;
        }

        @Override
        @NotNull
        public FileVisitResult preVisitDirectory(
                Path directory,
                @NotNull BasicFileAttributes preVisitDirectory)
        throws IOException {
            if (!directory.equals(root) && excluded.isSatisfiedBy(relative(directory))) {
                return SKIP_SUBTREE;
            }
            openDirectories.push(new ArrayList<>());
            return CONTINUE;
        }

        @Override
        @NotNull
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
            // liens symboliques, tubes, sockets et périphériques ne sont pas synchronisés
            if (attributes.isRegularFile() && !isTemporary(file)) {
                RelativePath path = relative(file);
                if (!excluded.isSatisfiedBy(path)) {
                    FileMetadata metadata = new FileMetadata(attributes.lastModifiedTime().toInstant(), attributes.size());
                    openDirectories.element().add(new FileEntry(path, metadata));
                }
            }
            return CONTINUE;
        }

        @Override
        @NotNull
        public FileVisitResult visitFileFailed(Path file, @NotNull IOException exception) throws IOException {
            if (exception instanceof NoSuchFileException && !file.equals(root)) {
                return CONTINUE;   // supprimé pendant le parcours : il est absent
            }
            throw new IOException("Parcours de " + file + " impossible : " + exception.getMessage(), exception);
        }

        @Override
        @NotNull
        public FileVisitResult postVisitDirectory(Path directory, IOException exception) throws IOException {
            if (exception != null) {
                throw new IOException("Lecture du dossier " + directory + " interrompue : " + exception.getMessage(),
                        exception);
            }
            List<FileNode> children = openDirectories.pop();
            if (directory.equals(root)) {
                result = DirectoryEntry.root(children);
            } else {
                openDirectories.element().add(new DirectoryEntry(relative(directory), children));
            }
            return CONTINUE;
        }

        DirectoryEntry result() throws IOException {
            if (result == null) {
                throw new NoSuchFileException(root.toString(), null, "racine du côté introuvable");
            }
            return result;
        }
    }
}
