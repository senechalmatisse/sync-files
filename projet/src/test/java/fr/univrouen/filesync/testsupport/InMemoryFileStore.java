package fr.univrouen.filesync.testsupport;

import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.TransientStoreException;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;
import fr.univrouen.filesync.domain.tree.Snapshot;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Double de test du port {@link FileStore} : un côté en mémoire, qui respecte le contrat du port
 * à la lettre (parent exigé, dossier non vide refusé…) pour révéler un plan mal ordonné.
 *
 * <p>En précision à la seconde, il tronque les dates écrites comme un serveur WebDAV ; avec
 * {@link #settingOwnDates}, il date lui-même ce qu'il reçoit, comme un serveur qui ignore
 * {@code X-OC-MTime}. Un chemin marqué par {@link #failOn(String)} fait échouer toute opération qui
 * le touche ; {@link #failTransiently} simule des échecs passagers ({@link TransientStoreException}),
 * la racine visant le parcours.</p>
 */
public final class InMemoryFileStore implements FileStore {

    private sealed interface Node permits StoredFile, StoredDirectory {
    }

    private record StoredFile(byte[] content, Instant modified) implements Node {
    }

    private record StoredDirectory() implements Node {
    }

    private final Map<RelativePath, Node> nodes = new TreeMap<>();
    private final Set<RelativePath> failing = new HashSet<>();
    private final Map<RelativePath, Integer> transientFailures = new HashMap<>();
    private final boolean secondPrecision;
    private Instant ownDate;

    /** Un côté vide, aux dates exactes, comme un dossier local. */
    public InMemoryFileStore() {
        this(false);
    }

    private InMemoryFileStore(boolean secondPrecision) {
        this.secondPrecision = secondPrecision;
    }

    /** @return un côté vide qui tronque les dates à la seconde, comme un serveur WebDAV */
    public static InMemoryFileStore withSecondPrecision() {
        return new InMemoryFileStore(true);
    }

    // préparation

    /**
     * Crée ou remplace un fichier, et ses dossiers parents s'il le faut.
     *
     * @param path     chemin du fichier
     * @param content  contenu
     * @param modified date de modification
     * @return ce côté
     */
    public InMemoryFileStore file(String path, String content, Instant modified) {
        RelativePath file = RelativePath.of(path);
        createParents(file);
        nodes.put(file, new StoredFile(content.getBytes(StandardCharsets.UTF_8), stored(modified)));
        return this;
    }

    /**
     * @param path chemin du dossier, créé avec ses parents
     * @return ce côté
     */
    public InMemoryFileStore directory(String path) {
        RelativePath directory = RelativePath.of(path);
        createParents(directory);
        nodes.put(directory, new StoredDirectory());
        return this;
    }

    /**
     * Supprime un chemin et tout son contenu, comme le ferait l'utilisateur.
     *
     * @param path chemin à supprimer
     * @return ce côté
     */
    public InMemoryFileStore remove(String path) {
        RelativePath removed = RelativePath.of(path);
        nodes.keySet().removeIf(p -> p.equals(removed) || removed.isAncestorOf(p));
        return this;
    }

    /**
     * @param path chemin dont toute opération échouera
     * @return ce côté
     */
    public InMemoryFileStore failOn(String path) {
        failing.add(RelativePath.of(path));
        return this;
    }

    /**
     * @param path  chemin dont les prochaines opérations échoueront pour une raison passagère ; la
     *              racine ({@code ""}) vise le parcours
     * @param times nombre d'échecs avant que les opérations réussissent
     * @return ce côté
     */
    public InMemoryFileStore failTransiently(String path, int times) {
        transientFailures.put(RelativePath.of(path), times);
        return this;
    }

    /**
     * @param date la date que reçoit tout fichier écrit, quelle que soit la date demandée
     * @return ce côté
     */
    public InMemoryFileStore settingOwnDates(Instant date) {
        ownDate = date;
        return this;
    }

    // inspection

    /** @return l'instantané de ce côté, sans exclusion */
    public Snapshot snapshot() {
        return Snapshot.of(DirectoryEntry.root(children(RelativePath.ROOT, PathSpecification.none())));
    }

    /**
     * @param path un chemin
     * @return {@code true} s'il existe
     */
    public boolean exists(String path) {
        return nodes.containsKey(RelativePath.of(path));
    }

    /**
     * @param path un chemin
     * @return {@code true} si c'est un dossier
     */
    public boolean isDirectory(String path) {
        return nodes.get(RelativePath.of(path)) instanceof StoredDirectory;
    }

    /**
     * @param path un chemin
     * @return le contenu du fichier, vide si ce n'est pas un fichier
     */
    public Optional<String> content(String path) {
        if (nodes.get(RelativePath.of(path)) instanceof StoredFile file) {
            return Optional.of(new String(file.content(), StandardCharsets.UTF_8));
        }
        return Optional.empty();
    }

    /**
     * @param path un chemin
     * @return la date du fichier, vide si ce n'est pas un fichier
     */
    public Optional<Instant> modified(String path) {
        if (nodes.get(RelativePath.of(path)) instanceof StoredFile file) {
            return Optional.of(file.modified());
        }
        return Optional.empty();
    }

    /** @return les chemins présents, triés */
    public List<String> paths() {
        List<String> paths = new ArrayList<>();
        for (RelativePath path : nodes.keySet()) {
            paths.add(path.value());
        }
        return paths;
    }

    // port FileStore

    @Override
    public DirectoryEntry scan(PathSpecification excluded) throws IOException {
        checkNoTransientFailure(RelativePath.ROOT);
        return DirectoryEntry.root(children(RelativePath.ROOT, excluded));
    }

    @Override
    public InputStream read(RelativePath path) throws IOException {
        requireNotRoot(path);
        checkNotFailing(path);
        if (nodes.get(path) instanceof StoredFile file) {
            return new ByteArrayInputStream(file.content().clone());
        }
        throw new FileNotFoundException("Fichier absent : " + path);
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
        requireNotRoot(path);
        checkNotFailing(path);
        requireParentDirectory(path);
        if (nodes.get(path) instanceof StoredDirectory) {
            throw new IOException("Un dossier occupe déjà " + path);
        }
        byte[] data;
        try (InputStream in = content.open()) {
            data = in.readAllBytes();
        }
        if (data.length != content.size()) {
            throw new IOException("Taille lue " + data.length + " au lieu de " + content.size() + " : " + path);
        }
        Instant obtained = stored(lastModified);
        nodes.put(path, new StoredFile(data, obtained));
        return obtained;
    }

    @Override
    public void delete(RelativePath path) throws IOException {
        requireNotRoot(path);
        checkNotFailing(path);
        Node node = nodes.get(path);
        if (node == null) {
            return;
        }
        if (node instanceof StoredDirectory && nodes.keySet().stream().anyMatch(path::isAncestorOf)) {
            throw new IOException("Dossier non vide : " + path);
        }
        nodes.remove(path);
    }

    @Override
    public void createDirectory(RelativePath path) throws IOException {
        requireNotRoot(path);
        checkNotFailing(path);
        requireParentDirectory(path);
        Node node = nodes.get(path);
        if (node instanceof StoredFile) {
            throw new IOException("Un fichier occupe déjà " + path);
        }
        nodes.put(path, new StoredDirectory());
    }

    // outils

    private List<FileNode> children(RelativePath directory, PathSpecification excluded) {
        List<FileNode> children = new ArrayList<>();
        for (Map.Entry<RelativePath, Node> entry : nodes.entrySet()) {
            RelativePath path = entry.getKey();
            if (!path.parent().orElseThrow().equals(directory) || excluded.isSatisfiedBy(path)) {
                continue;
            }
            switch (entry.getValue()) {
                case StoredFile file -> children.add(
                        new FileEntry(path, new FileMetadata(file.modified(), file.content().length)));
                case StoredDirectory _ -> children.add(new DirectoryEntry(path, children(path, excluded)));
            }
        }
        return children;
    }

    private void createParents(RelativePath path) {
        for (RelativePath parent = path.parent().orElseThrow(); !parent.isRoot();
             parent = parent.parent().orElseThrow()) {
            nodes.putIfAbsent(parent, new StoredDirectory());
        }
    }

    private void requireParentDirectory(RelativePath path) throws IOException {
        RelativePath parent = path.parent().orElseThrow();
        if (!parent.isRoot() && !(nodes.get(parent) instanceof StoredDirectory)) {
            throw new IOException("Dossier parent absent : " + parent);
        }
    }

    private static void requireNotRoot(RelativePath path) {
        if (path.isRoot()) {
            throw new IllegalArgumentException("La racine d'un côté n'est ni lue, ni écrite, ni supprimée");
        }
    }

    private void checkNotFailing(RelativePath path) throws IOException {
        if (failing.contains(path)) {
            throw new IOException("Erreur simulée sur " + path);
        }
        checkNoTransientFailure(path);
    }

    private void checkNoTransientFailure(RelativePath path) throws TransientStoreException {
        Integer left = transientFailures.get(path);
        if (left != null && left > 0) {
            transientFailures.put(path, left - 1);
            throw new TransientStoreException("Coupure simulée sur \"" + path + "\"");
        }
    }

    private Instant stored(Instant instant) {
        if (ownDate != null) {
            return ownDate;
        }
        return secondPrecision ? instant.truncatedTo(ChronoUnit.SECONDS) : instant;
    }
}
