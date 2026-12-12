package fr.univrouen.filesync.adapters.replica.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.Snapshot;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Ce que le contrat du port ne couvre pas, propre au dossier local : liens symboliques,
 * confinement sous la racine, fichiers temporaires, droits et noms non synchronisables.
 */
@Tag("integration")
@DisplayName("Côté local : liens, confinement et écriture")
class LocalFileStoreTest {

    private static final Instant T1 = Instant.parse("2025-03-14T15:09:26.535Z");

    @TempDir
    Path folder;

    @Test
    @DisplayName("la copie porte la date de l'original, à la milliseconde (BUG-06)")
    void copyKeepsTheOriginalDate() throws IOException {
        LocalFileStore store = new LocalFileStore(Files.createDirectories(folder.resolve("B")));

        Instant obtained = store.write(RelativePath.of("h.txt"), content("h"), T1);

        assertEquals(T1, obtained, "date obtenue");
        assertEquals(T1.toEpochMilli(), Files.getLastModifiedTime(folder.resolve("B/h.txt")).toMillis());
    }

    @Test
    @DisplayName("le parcours ignore les liens symboliques vers un fichier ou un dossier (EF-04)")
    void scanIgnoresSymbolicLinks() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        Path outside = Files.createDirectories(folder.resolve("dehors"));
        Files.writeString(outside.resolve("secret.txt"), "hors du côté");
        Files.writeString(root.resolve("vrai.txt"), "vrai");
        assumeTrue(symlink(root.resolve("lien-dossier"), outside), "liens symboliques impossibles ici");
        symlink(root.resolve("lien-fichier.txt"), outside.resolve("secret.txt"));

        Snapshot snapshot = Snapshot.of(new LocalFileStore(root).scan(PathSpecification.none()));

        assertEquals(List.of("vrai.txt"), paths(snapshot));
    }

    @Test
    @DisplayName("aucune opération ne traverse un lien symbolique vers l'extérieur (ENF-06)")
    void operationsNeverGoThroughSymbolicLinks() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        Path outside = Files.createDirectories(folder.resolve("dehors"));
        Files.writeString(outside.resolve("cible.txt"), "à protéger");
        assumeTrue(symlink(root.resolve("lien"), outside), "liens symboliques impossibles ici");
        LocalFileStore store = new LocalFileStore(root);

        assertThrows(IOException.class, () -> store.write(RelativePath.of("lien/cible.txt"), content("écrasé"), T1));
        assertThrows(IOException.class, () -> store.read(RelativePath.of("lien/cible.txt")));
        assertThrows(IOException.class, () -> store.delete(RelativePath.of("lien/cible.txt")));
        assertThrows(IOException.class, () -> store.createDirectory(RelativePath.of("lien/nouveau")));
        assertThrows(IOException.class, () -> store.delete(RelativePath.of("lien")));

        assertEquals("à protéger", Files.readString(outside.resolve("cible.txt")));
        assertFalse(Files.exists(outside.resolve("nouveau")));
        assertTrue(Files.isSymbolicLink(root.resolve("lien")));
    }

    @Test
    @DisplayName("un lien symbolique n'est jamais remplacé par une copie")
    void symbolicLinkIsNotReplaced() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        Path outside = Files.writeString(folder.resolve("cible.txt"), "à protéger");
        assumeTrue(symlink(root.resolve("f.txt"), outside), "liens symboliques impossibles ici");

        assertThrows(IOException.class, () -> new LocalFileStore(root).write(RelativePath.of("f.txt"), content("x"), T1));

        assertTrue(Files.isSymbolicLink(root.resolve("f.txt")));
        assertEquals("à protéger", Files.readString(outside));
    }

    @Test
    @DisplayName("une racine désignée par un lien est remplacée par le dossier réel")
    void rootThroughSymbolicLinkIsResolved() throws IOException {
        Path real = Files.createDirectories(folder.resolve("reel"));
        assumeTrue(symlink(folder.resolve("raccourci"), real), "liens symboliques impossibles ici");

        assertEquals(real.toRealPath(), new LocalFileStore(folder.resolve("raccourci")).root());
    }

    @Test
    @DisplayName("une racine absente ou qui n'est pas un dossier est refusée")
    void missingOrFileRootIsRefused() throws IOException {
        Path file = Files.writeString(folder.resolve("f.txt"), "f");

        assertThrows(IOException.class, () -> new LocalFileStore(folder.resolve("absent")));
        assertThrows(IOException.class, () -> new LocalFileStore(file));
    }

    @Test
    @DisplayName("un dossier illisible fait échouer le parcours : rien ne passe pour supprimé")
    void unreadableDirectoryMakesScanFail() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        Path locked = Files.createDirectories(root.resolve("verrouille"));
        Files.writeString(locked.resolve("f.txt"), "f");
        assumeTrue(Files.getFileStore(root).supportsFileAttributeView("posix"), "droits POSIX indisponibles");
        Files.setPosixFilePermissions(locked, Set.of());
        try {
            assumeTrue(!Files.isReadable(locked), "droits ignorés ici (super-utilisateur ?)");

            assertThrows(IOException.class, () -> new LocalFileStore(root).scan(PathSpecification.none()));
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
        }
    }

    @Test
    @DisplayName("un fichier temporaire d'écriture interrompue est invisible et n'empêche pas de supprimer son dossier")
    void leftoverTemporaryFilesAreInvisible() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        Path docs = Files.createDirectories(root.resolve("docs"));
        Files.writeString(docs.resolve(LocalFileStore.TEMPORARY_PREFIX + "1234" + LocalFileStore.TEMPORARY_SUFFIX), "reste");
        LocalFileStore store = new LocalFileStore(root);

        assertEquals(List.of("docs"), paths(Snapshot.of(store.scan(PathSpecification.none()))));
        store.delete(RelativePath.of("docs"));

        assertFalse(Files.exists(docs));
    }

    @Test
    @DisplayName("une écriture réussie ou interrompue ne laisse aucun fichier temporaire")
    void writesLeaveNoTemporaryFile() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        LocalFileStore store = new LocalFileStore(root);
        store.write(RelativePath.of("f.txt"), content("ok"), T1);
        FileContent failing = new FileContent() {
            @Override
            public InputStream open() throws IOException {
                throw new IOException("source illisible (test)");
            }

            @Override
            public long size() {
                return 3;
            }
        };

        assertThrows(IOException.class, () -> store.write(RelativePath.of("g.txt"), failing, T1));

        try (Stream<Path> files = Files.list(root)) {
            assertEquals(List.of("f.txt"), files.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    @DisplayName("remplacer un fichier conserve ses droits, par exemple l'exécution")
    void replacingKeepsPermissions() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        Path script = Files.writeString(root.resolve("run.sh"), "echo 1");
        assumeTrue(Files.getFileStore(root).supportsFileAttributeView("posix"), "droits POSIX indisponibles");
        Set<PosixFilePermission> executable = PosixFilePermissions.fromString("rwxr-x---");
        Files.setPosixFilePermissions(script, executable);

        new LocalFileStore(root).write(RelativePath.of("run.sh"), content("echo 2"), T1);

        assertEquals("echo 2", Files.readString(script));
        assertEquals(executable, Files.getPosixFilePermissions(script));
    }

    @Test
    @DisplayName("un nom avec caractère de contrôle arrête le parcours avec un message lisible")
    void controlCharacterInNameStopsTheScan() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        Path odd;
        try {
            odd = root.resolve("ligne\nsuivante.txt");
            Files.writeString(odd, "x");
        } catch (InvalidPathException | IOException e) {
            assumeTrue(false, "nom avec saut de ligne impossible ici : " + e.getMessage());
            return;
        }
        Files.setLastModifiedTime(odd, FileTime.from(T1));

        IOException refused = assertThrows(IOException.class,
                () -> new LocalFileStore(root).scan(PathSpecification.none()));

        assertTrue(refused.getMessage().contains("ligne\\u000Asuivante.txt"), refused.getMessage());
        assertTrue(refused.getMessage().contains("renommez"), refused.getMessage());
    }

    @Test
    @DisplayName("un nom qui ne désigne pas un seul élément sur ce système est refusé")
    void nameThatIsNotASingleElementIsRefused() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        LocalFileStore store = new LocalFileStore(root);
        String separator = root.getFileSystem().getSeparator();
        assumeTrue(!"/".equals(separator), "sous Unix, l'antislash est un caractère ordinaire");

        assertThrows(IOException.class, () -> store.write(RelativePath.of("a" + separator + "b"), content("x"), T1));
    }

    @Test
    @DisplayName("sous Unix, un antislash fait partie du nom")
    void backslashIsAnOrdinaryCharacterOnUnix() throws IOException {
        Path root = Files.createDirectories(folder.resolve("A"));
        assumeTrue("/".equals(root.getFileSystem().getSeparator()), "système non Unix");
        LocalFileStore store = new LocalFileStore(root);

        store.write(RelativePath.of("a\\b.txt"), content("x"), T1);

        assertTrue(Files.isRegularFile(root.resolve("a\\b.txt")));
        assertEquals(FileEntry.class, Snapshot.of(store.scan(PathSpecification.none()))
                .node(RelativePath.of("a\\b.txt")).orElseThrow().getClass());
    }

    // outils

    private static boolean symlink(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
            return true;
        } catch (IOException | UnsupportedOperationException e) {
            return false;
        }
    }

    private static List<String> paths(Snapshot snapshot) {
        return snapshot.paths().stream().map(RelativePath::value).sorted().toList();
    }

    private static FileContent content(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new FileContent() {
            @Override
            public InputStream open() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public long size() {
                return bytes.length;
            }
        };
    }
}
