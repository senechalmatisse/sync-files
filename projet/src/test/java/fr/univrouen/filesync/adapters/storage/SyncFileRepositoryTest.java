package fr.univrouen.filesync.adapters.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.adapters.xml.SecureXml;
import fr.univrouen.filesync.domain.port.ProfileAlreadyExistsException;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Dépôt des fichiers {@code .sync} sur un vrai dossier : emplacement, validité, atomicité et
 * fichiers hostiles.
 */
@Tag("integration")
@DisplayName("Dépôt des fichiers .sync")
class SyncFileRepositoryTest {

    private static final Instant T1 = Instant.parse("2026-12-01T10:00:00.123456789Z");

    @TempDir
    Path folder;

    @Test
    @DisplayName("créer écrit <nom>.sync dans le dossier d'état, créé au besoin, valide selon sync.dtd")
    void createWritesAValidSyncFile() throws Exception {
        Path state = folder.resolve("etat");
        SyncFileRepository repository = new SyncFileRepository(state);

        repository.create(profile(Registry.empty()));

        Path file = state.resolve("p.sync");
        assertTrue(Files.isRegularFile(file));
        assertEquals(List.of("p.sync"), names(state));
        try (InputStream in = Files.newInputStream(file)) {
            SecureXml.parse(in, file.toString(), ProfileXmlMapper.GRAMMAR, new DefaultHandler());
        }
        assertFalse(Files.exists(state.resolve("sync.dtd")), "aucune copie de la DTD à côté du fichier");
    }

    @Test
    @DisplayName("recréer un profil est refusé et laisse le fichier intact octet pour octet (BUG-04)")
    void recreatingIsRefusedAndKeepsTheFile() throws IOException {
        SyncFileRepository repository = new SyncFileRepository(folder);
        repository.create(profile(registry()));
        byte[] before = Files.readAllBytes(folder.resolve("p.sync"));

        assertThrows(ProfileAlreadyExistsException.class, () -> repository.create(profile(Registry.empty())));

        assertArrayEquals(before, Files.readAllBytes(folder.resolve("p.sync")));
        assertEquals(List.of("p.sync"), names(folder));
    }

    @Test
    @DisplayName("enregistrer remplace le fichier sans laisser de fichier temporaire")
    void saveReplacesWithoutLeftovers() throws IOException {
        SyncFileRepository repository = new SyncFileRepository(folder);
        repository.create(profile(Registry.empty()));

        repository.save(profile(registry()));

        assertEquals(registry(), repository.find(new ProfileName("p")).orElseThrow().registry());
        assertEquals(List.of("p.sync"), names(folder));
    }

    @Test
    @DisplayName("un fichier temporaire laissé par une coupure ne gêne ni la lecture ni l'écriture")
    void leftoverTemporaryFileIsHarmless() throws IOException {
        SyncFileRepository repository = new SyncFileRepository(folder);
        repository.create(profile(registry()));
        Files.writeString(folder.resolve(".p.sync.123456.tmp"), "<sync tronqu");

        repository.save(profile(Registry.empty()));

        assertEquals(Registry.empty(), repository.find(new ProfileName("p")).orElseThrow().registry());
    }

    @Test
    @DisplayName("un fichier p.sync avec une entité externe est refusé sans rien en révéler (S9)")
    void externalEntityInSyncFileIsRefused() throws IOException {
        Path secret = Files.writeString(folder.resolve("secret.txt"), "CONTENU-SECRET-LOCAL");
        Path state = Files.createDirectories(folder.resolve("etat"));
        Files.writeString(state.resolve("p.sync"), "<?xml version=\"1.0\"?>\n<!DOCTYPE sync [ <!ENTITY xxe SYSTEM \""
                + secret.toUri() + "\"> ]>\n<sync version=\"2\"><profile><name>p</name>"
                + "<side id=\"A\">file:///data/A/</side><side id=\"B\">file:///data/B/</side></profile>"
                + "<registry><entry date-a=\"2025-01-01T10:00:00Z\" date-b=\"2025-01-01T10:00:00Z\">&xxe;</entry>"
                + "</registry></sync>\n");

        IOException refused = assertThrows(IOException.class,
                () -> new SyncFileRepository(state).find(new ProfileName("p")));

        assertFalse(refused.getMessage().contains("CONTENU-SECRET-LOCAL"), refused.getMessage());
        assertTrue(refused.getMessage().contains("p.sync"), refused.getMessage());
    }

    @Test
    @DisplayName("un fichier qui contient un autre profil que son nom est refusé")
    void fileNamedAfterAnotherProfileIsRefused() throws IOException {
        SyncFileRepository repository = new SyncFileRepository(folder);
        repository.create(profile(Registry.empty()));
        Files.move(folder.resolve("p.sync"), folder.resolve("q.sync"));

        IOException refused = assertThrows(IOException.class, () -> repository.find(new ProfileName("q")));

        assertTrue(refused.getMessage().contains("« p »") && refused.getMessage().contains("« q »"),
                refused.getMessage());
    }

    @Test
    @DisplayName("un fichier tronqué est refusé, jamais lu comme un registre vide")
    void truncatedFileIsRefused() throws IOException {
        SyncFileRepository repository = new SyncFileRepository(folder);
        repository.create(profile(registry()));
        byte[] full = Files.readAllBytes(folder.resolve("p.sync"));
        Files.write(folder.resolve("p.sync"), java.util.Arrays.copyOf(full, full.length / 2));

        assertThrows(IOException.class, () -> repository.find(new ProfileName("p")));
    }

    @Test
    @DisplayName("écriture interrompue : l'ancien fichier reste entier et aucun temporaire ne reste (ENF-04)")
    void interruptedWriteKeepsThePreviousFile() throws IOException {
        TextRepository repository = new TextRepository(folder);
        repository.put("cle", "version complète d'origine");

        assertThrows(IOException.class, () -> repository.put("cle", TextRepository.CRASH));

        assertEquals(Optional.of("version complète d'origine"), repository.get());
        assertEquals(List.of("cle.txt"), names(folder));
    }

    @Test
    @DisplayName("création sans écrasement, même par le gabarit commun")
    void storeNewNeverReplaces() throws IOException {
        TextRepository repository = new TextRepository(folder);
        repository.create("premier");

        assertThrows(FileAlreadyExistsException.class, () -> repository.create("second"));

        assertEquals(Optional.of("premier"), repository.get());
        assertEquals(List.of("cle.txt"), names(folder));
    }

    @Test
    @DisplayName("un nom de fichier qui sortirait du dossier est refusé")
    void fileNameOutsideTheFolderIsRefused() {
        TextRepository repository = new TextRepository(folder);

        assertThrows(IllegalArgumentException.class, () -> repository.put("../evasion", "x"));
        assertThrows(IllegalArgumentException.class, () -> repository.put("sous/dossier", "x"));
    }

    // outils

    /** Dépôt minimal de textes, pour éprouver le gabarit commun avec une écriture qui échoue. */
    private static final class TextRepository extends AbstractFileRepository<String, String> {

        static final String CRASH = "<arrêt brutal>";

        TextRepository(Path directory) {
            super(directory);
        }

        void put(String key, String value) throws IOException {
            store(key, value);
        }

        void create(String value) throws IOException {
            storeNew("cle", value);
        }

        Optional<String> get() throws IOException {
            return load("cle");
        }

        @Override
        protected String fileName(String key) {
            return key + ".txt";
        }

        @Override
        protected void write(String value, OutputStream out) throws IOException {
            if (CRASH.equals(value)) {
                out.write("début d'une nouvelle version".getBytes(StandardCharsets.UTF_8));
                out.flush();
                throw new IOException("Arrêt brutal simulé au milieu de l'écriture");
            }
            out.write(value.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        protected String read(InputStream in, Path file) throws IOException {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Profile profile(Registry registry) {
        return Profile.builder().name("p")
                .sideA(URI.create("file:///data/A/")).sideB(URI.create("file:///data/B/"))
                .registry(registry).build();
    }

    private static Registry registry() {
        return Registry.of(List.of(RegistryEntry.directory(RelativePath.of("docs")),
                RegistryEntry.file(RelativePath.of("docs/f.txt"), T1, T1)), T1);
    }

    private static List<String> names(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }
}
