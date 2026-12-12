package fr.univrouen.filesync.domain.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import fr.univrouen.filesync.domain.filter.GlobSpecification;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;
import fr.univrouen.filesync.domain.tree.Snapshot;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contrat du port {@link FileStore}, le même pour toutes les implémentations : chaque côté
 * (mémoire, dossier local, WebDAV au lot 5) a une sous-classe qui ne fournit qu'un côté vide.
 *
 * <p>Les dates sont comparées à celle que l'implémentation rend à l'écriture : un côté peut
 * tronquer une date (WebDAV à la seconde), mais il doit toujours rendre au parcours la date qu'il
 * a annoncée, puisque c'est celle que le registre retient.</p>
 */
public abstract class FileStoreContractTest {

    /** Date avec millisecondes, avant tout sync. */
    protected static final Instant T1 = Instant.parse("2025-03-14T15:09:26.535Z");
    /** Date plus récente. */
    protected static final Instant T2 = Instant.parse("2026-06-01T08:00:00Z");

    private FileStore store;

    /**
     * @return un côté vide, neuf pour chaque test
     * @throws IOException si le côté ne peut pas être préparé
     */
    protected abstract FileStore newEmptyStore() throws IOException;

    @BeforeEach
    void openEmptyStore() throws IOException {
        store = newEmptyStore();
    }

    /**
     * @return {@code true} si ce côté accepte les noms non ASCII ; un dossier local dépend de
     *         l'encodage des noms de fichiers de la JVM, ASCII seulement sous une locale POSIX
     */
    protected boolean acceptsNonAsciiNames() {
        return true;
    }

    /**
     * @param name un nom de fichier
     * @return {@code true} si ce côté sait écrire un fichier de ce nom ; un dossier local dépend de
     *         son système : Windows interdit {@code < > : " | ? *}. Un nom que le côté ne sait pas
     *         écrire doit être refusé par une {@link IOException}, sans rien créer.
     */
    protected boolean acceptsName(String name) {
        return true;
    }

    /**
     * @return {@code true} si ce côté donne à un fichier écrit la date demandée ; un serveur WebDAV
     *         qui ignore {@code X-OC-MTime} date lui-même ce qu'il reçoit : la date obtenue est
     *         alors seulement celle que le parcours relit
     */
    protected boolean keepsRequestedDates() {
        return true;
    }

    /** @return le côté du test en cours */
    protected FileStore store() {
        return store;
    }

    // parcours

    @Test
    @DisplayName("un côté vide n'a que sa racine")
    void emptySideHasOnlyItsRoot() throws IOException {
        DirectoryEntry root = store.scan(PathSpecification.none());

        assertEquals(RelativePath.ROOT, root.path());
        assertEquals(List.of(), root.children());
    }

    @Test
    @DisplayName("le parcours rend fichiers et dossiers à toute profondeur, avec taille et date")
    void scanListsFilesAndDirectoriesRecursively() throws IOException {
        mkdir("docs");
        mkdir("docs/sub");
        mkdir("vide");
        Instant x = write("docs/sub/x.txt", "contenu x", T1);
        Instant a = write("a.txt", "a", T2);

        Snapshot snapshot = Snapshot.of(store.scan(PathSpecification.none()));

        assertEquals(List.of("a.txt", "docs", "docs/sub", "docs/sub/x.txt", "vide"), paths(snapshot));
        FileEntry file = assertInstanceOf(FileEntry.class, node(snapshot, "docs/sub/x.txt"));
        assertEquals(9, file.metadata().size(), "taille de docs/sub/x.txt");
        assertEquals(x, file.metadata().lastModified(), "date rendue par le parcours");
        assertEquals(a, ((FileEntry) node(snapshot, "a.txt")).metadata().lastModified());
        assertInstanceOf(DirectoryEntry.class, node(snapshot, "vide"));
    }

    @Test
    @DisplayName("un chemin exclu disparaît du parcours avec tout son contenu")
    void scanSkipsExcludedPathsWithTheirContent() throws IOException {
        mkdir("build");
        write("build/out.bin", "binaire", T1);
        write("notes.txt", "notes", T1);
        write("cache.tmp", "temporaire", T1);

        Snapshot snapshot = Snapshot.of(store.scan(GlobSpecification.of(List.of("build", "*.tmp"))));

        assertEquals(List.of("notes.txt"), paths(snapshot));
    }

    // lecture et écriture

    @Test
    @DisplayName("un fichier écrit se relit à l'identique et rend la date annoncée à l'écriture")
    void writtenFileIsReadBack() throws IOException {
        Instant obtained = write("f.txt", "bonjour", T1);

        assertEquals("bonjour", read("f.txt"));
        assertEquals(obtained, ((FileEntry) node(snapshot(), "f.txt")).metadata().lastModified());
        if (keepsRequestedDates()) {
            assertTrue(Math.abs(obtained.toEpochMilli() - T1.toEpochMilli()) < 2_000,
                    "date obtenue " + obtained + " trop loin de la date demandée " + T1);
        }
    }

    @Test
    @DisplayName("écrire de nouveau remplace contenu et date")
    void writeReplacesContentAndDate() throws IOException {
        write("f.txt", "version 1", T1);

        Instant obtained = write("f.txt", "version 2, plus longue", T2);

        assertEquals("version 2, plus longue", read("f.txt"));
        assertEquals(obtained, ((FileEntry) node(snapshot(), "f.txt")).metadata().lastModified());
        assertEquals(List.of("f.txt"), paths(snapshot()));
    }

    @Test
    @DisplayName("écrire dans un dossier absent est refusé : le plan crée d'abord les dossiers")
    void writeRequiresParentDirectory() throws IOException {
        assertThrows(IOException.class, () -> write("absent/f.txt", "x", T1));
        assertEquals(List.of(), paths(snapshot()), "rien ne doit avoir été créé");
    }

    @Test
    @DisplayName("écrire à la place d'un dossier est refusé")
    void writeOverDirectoryIsRefused() throws IOException {
        mkdir("docs");

        assertThrows(IOException.class, () -> write("docs", "x", T1));
        assertInstanceOf(DirectoryEntry.class, node(snapshot(), "docs"));
    }

    @Test
    @DisplayName("une écriture interrompue laisse l'ancien fichier intact, sans fichier parasite")
    void failedWriteKeepsPreviousFile() throws IOException {
        Instant before = write("f.txt", "ancienne version", T1);

        assertThrows(IOException.class, () -> store.write(RelativePath.of("f.txt"),
                interrupted(), T2));

        assertEquals("ancienne version", read("f.txt"));
        assertEquals(before, ((FileEntry) node(snapshot(), "f.txt")).metadata().lastModified());
        assertEquals(List.of("f.txt"), paths(snapshot()));
    }

    @Test
    @DisplayName("un contenu plus court que la taille annoncée est refusé")
    void sizeMismatchIsRefused() throws IOException {
        write("f.txt", "ancienne version", T1);
        FileContent truncated = new FileContent() {
            @Override
            public InputStream open() {
                return new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8));
            }

            @Override
            public long size() {
                return 10;
            }
        };

        assertThrows(IOException.class, () -> store.write(RelativePath.of("f.txt"), truncated, T2));
        assertEquals("ancienne version", read("f.txt"));
    }

    @Test
    @DisplayName("lire un fichier absent échoue")
    void readOfMissingFileFails() {
        assertThrows(IOException.class, () -> read("absent.txt"));
    }

    // dossiers et suppressions

    @Test
    @DisplayName("supprimer : fichier et dossier vide oui, dossier non vide non")
    void deleteRemovesFilesAndEmptyDirectoriesOnly() throws IOException {
        mkdir("docs");
        write("docs/f.txt", "f", T1);

        assertThrows(IOException.class, () -> store.delete(RelativePath.of("docs")));
        assertEquals(List.of("docs", "docs/f.txt"), paths(snapshot()));

        store.delete(RelativePath.of("docs/f.txt"));
        store.delete(RelativePath.of("docs"));

        assertEquals(List.of(), paths(snapshot()));
    }

    @Test
    @DisplayName("supprimer un chemin absent ne fait rien")
    void deleteOfMissingPathDoesNothing() throws IOException {
        store.delete(RelativePath.of("absent.txt"));
        store.delete(RelativePath.of("absent/sous/dossier"));

        assertEquals(List.of(), paths(snapshot()));
    }

    @Test
    @DisplayName("créer un dossier : sans effet s'il existe, refusé sans parent ou sur un fichier")
    void createDirectoryRules() throws IOException {
        mkdir("docs");
        mkdir("docs");
        write("f.txt", "f", T1);

        assertThrows(IOException.class, () -> mkdir("absent/sous"));
        assertThrows(IOException.class, () -> mkdir("f.txt"));
        assertEquals(List.of("docs", "f.txt"), paths(snapshot()));
    }

    @Test
    @DisplayName("la racine n'est ni lue, ni écrite, ni supprimée")
    void rootIsProtected() {
        assertThrows(IllegalArgumentException.class, () -> store.read(RelativePath.ROOT));
        assertThrows(IllegalArgumentException.class, () -> store.write(RelativePath.ROOT, content("x"), T1));
        assertThrows(IllegalArgumentException.class, () -> store.delete(RelativePath.ROOT));
        assertThrows(IllegalArgumentException.class, () -> store.createDirectory(RelativePath.ROOT));
    }

    @Test
    @DisplayName("espaces, symboles XML et pour-cent dans les noms ; refus net d'un nom que le système interdit")
    void unusualAsciiNamesAreSupported() throws IOException {
        assertNamesSupported("dossier & co", List.of("a b", " espace devant", "<x> \"y\" 'z'.md", "100%.txt", "a;b=c#d"));
    }

    @Test
    @DisplayName("accents et émojis dans les noms")
    void nonAsciiNamesAreSupported() throws IOException {
        assumeTrue(acceptsNonAsciiNames(), "noms non ASCII impossibles avec l'encodage des noms de cette JVM");
        assertNamesSupported("dossier é", List.of("été & hiver.txt", "ação", "😀.png"));
    }

    private void assertNamesSupported(String directory, List<String> names) throws IOException {
        mkdir(directory);
        List<String> written = new ArrayList<>();
        for (String name : names) {
            String path = directory + "/" + name;
            if (acceptsName(name)) {
                write(path, name, T1);
                written.add(path);
            } else {
                assertThrows(IOException.class, () -> write(path, name, T1), "nom interdit par ce système : " + path);
            }
        }

        Snapshot snapshot = snapshot();

        for (String path : written) {
            assertEquals(path.substring(directory.length() + 1), read(path));
            assertInstanceOf(FileEntry.class, node(snapshot, path));
        }
        assertEquals(written.stream().sorted().toList(),
                paths(snapshot).stream().filter(path -> path.startsWith(directory + "/")).toList(),
                "un nom refusé ne laisse rien derrière lui");
    }

    // outils

    /** Écrit un fichier par le port ; rend la date obtenue. */
    protected Instant write(String path, String text, Instant date) throws IOException {
        return store.write(RelativePath.of(path), content(text), date);
    }

    /** Crée un dossier par le port. */
    protected void mkdir(String path) throws IOException {
        store.createDirectory(RelativePath.of(path));
    }

    /** Lit un fichier par le port. */
    protected String read(String path) throws IOException {
        try (InputStream in = store.read(RelativePath.of(path))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** @return l'instantané complet du côté */
    protected Snapshot snapshot() throws IOException {
        return Snapshot.of(store.scan(PathSpecification.none()));
    }

    /** @return les chemins d'un instantané, triés */
    protected static List<String> paths(Snapshot snapshot) {
        return snapshot.paths().stream().map(RelativePath::value).sorted().toList();
    }

    private static FileNode node(Snapshot snapshot, String path) {
        Optional<FileNode> node = snapshot.node(RelativePath.of(path));
        assertTrue(node.isPresent(), path + " absent du parcours");
        return node.get();
    }

    /** @return un contenu réouvrable */
    protected static FileContent content(String text) {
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

    /** @return un contenu dont la lecture échoue après quelques octets */
    private static FileContent interrupted() {
        byte[] bytes = "nouvelle version très longue".getBytes(StandardCharsets.UTF_8);
        return new FileContent() {
            @Override
            public InputStream open() {
                return new InputStream() {
                    private int position;

                    @Override
                    public int read() throws IOException {
                        if (position == 5) {
                            throw new IOException("Lecture interrompue (test)");
                        }
                        return position < bytes.length ? bytes[position++] & 0xFF : -1;
                    }
                };
            }

            @Override
            public long size() {
                return bytes.length;
            }
        };
    }
}
