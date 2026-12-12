package fr.univrouen.filesync.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.adapters.cli.CliRouter;
import fr.univrouen.filesync.adapters.cli.ExitCode;
import fr.univrouen.filesync.testsupport.Console;
import fr.univrouen.filesync.testsupport.JsonParser;
import fr.univrouen.filesync.testsupport.WebDavTestServer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Racine de composition : les sous-commandes assemblées derrière le routeur, sur de vrais dossiers.
 */
@DisplayName("Racine de composition")
class CompositionRootTest {

    private static final Instant T1 = Instant.parse("2026-01-01T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-01-02T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path work;

    private final Console out = new Console();
    private final Console err = new Console();

    @Test
    @DisplayName("FILESYNC_HOME désigne le dossier d'état, relatif au dossier courant ; sinon le dossier courant")
    void stateDirectory() {
        Path cwd = Path.of("/travail");

        assertEquals(cwd, CompositionRoot.stateDirectory(Map.of(), cwd));
        assertEquals(cwd, CompositionRoot.stateDirectory(Map.of(CompositionRoot.STATE_VARIABLE, " "), cwd));
        assertEquals(Path.of("/travail/etat"),
                CompositionRoot.stateDirectory(Map.of(CompositionRoot.STATE_VARIABLE, "etat"), cwd));
        assertEquals(Path.of("/ailleurs"),
                CompositionRoot.stateDirectory(Map.of(CompositionRoot.STATE_VARIABLE, "/ailleurs"), cwd));
    }

    @Test
    @DisplayName("new-profile, sync, syncstat : de bout en bout sur deux dossiers")
    void endToEnd() throws IOException {
        write("A/docs/f.txt", "f", T1);
        Files.createDirectories(work.resolve("B"));

        assertEquals(ExitCode.OK, run("", "new-profile", "p", "A", "B"));
        assertTrue(Files.isRegularFile(work.resolve("etat/p.sync")), "profil enregistré dans FILESYNC_HOME");

        assertEquals(ExitCode.OK, run("", "sync", "p"));
        assertEquals("f", Files.readString(work.resolve("B/docs/f.txt")));
        assertEquals(FileTime.from(T1), Files.getLastModifiedTime(work.resolve("B/docs/f.txt")));

        assertEquals(ExitCode.OK, run("", "sync", "p"));
        assertTrue(out.text().endsWith("Rien à faire : les deux côtés sont déjà synchronisés.\n"), out.text());

        write("A/docs/f.txt", "version A", T2);
        write("B/docs/f.txt", "version B", T2.plusSeconds(5));
        assertEquals(ExitCode.OK, run("b\n", "sync", "p"));
        assertEquals("version B", Files.readString(work.resolve("A/docs/f.txt")));

        assertEquals(ExitCode.OK, run("", "syncstat", "p"));
        assertTrue(out.text().contains("Profil : p\n"), out.text());
        assertEquals("", err.text());
    }

    @Test
    @DisplayName("sans réponse possible, un conflit reste en place : code 3")
    void conflictWithoutAnswer() throws IOException {
        write("A/f.txt", "f", T1);
        Files.createDirectories(work.resolve("B"));
        run("", "new-profile", "p", "A", "B");
        run("", "sync", "p");
        write("A/f.txt", "version A", T2);
        write("B/f.txt", "version B", T2.plusSeconds(5));

        assertEquals(ExitCode.UNRESOLVED_CONFLICTS, run("", "sync", "p"));
        assertEquals("version A", Files.readString(work.resolve("A/f.txt")));
        assertTrue(out.text().contains("entrée fermée"), out.text());
    }

    @Test
    @DisplayName("--quiet : rien sur la sortie standard ; --verbose : chaque opération")
    void quietAndVerbose() throws IOException {
        write("A/f.txt", "f", T1);
        Files.createDirectories(work.resolve("B"));

        assertEquals(ExitCode.OK, run("", "new-profile", "--quiet", "p", "A", "B"));
        assertEquals(ExitCode.OK, run("", "sync", "-q", "p"));
        assertEquals(ExitCode.OK, run("", "syncstat", "--quiet", "p"));
        assertEquals("", out.text());
        assertTrue(Files.isRegularFile(work.resolve("B/f.txt")));

        write("A/g.txt", "g", T2);
        assertEquals(ExitCode.OK, run("", "sync", "--verbose", "p"));
        assertTrue(out.text().contains("  A : " + work.resolve("A").toUri() + " (2 fichiers, 0 dossier, 2 octets)\n"),
                out.text());
        assertTrue(out.text().contains("  · A : lecture de g.txt\n"), out.text());
        assertTrue(out.text().contains("  · B : écriture de g.txt\n"), out.text());
        assertEquals("", err.text());
    }

    @Test
    @DisplayName("syncstat --format json : un document JSON complet")
    void jsonStatus() throws IOException {
        write("A/f.txt", "f", T1);
        Files.createDirectories(work.resolve("B"));
        run("", "new-profile", "-q", "--exclude", "*.tmp", "p", "A", "B");
        run("", "sync", "-q", "p");
        assertEquals("", out.text(), "--quiet n'écrit rien sur la sortie standard");

        assertEquals(ExitCode.OK, run("", "syncstat", "--format", "json", "p"));

        Map<String, Object> status = JsonParser.object(out.text());
        assertEquals("p", status.get("profile"));
        assertEquals(List.of("*.tmp"), status.get("exclusions"));
        assertEquals("2026-12-10T12:00:00Z", status.get("lastSync"));
        assertEquals(List.of(Map.of("path", "f.txt", "type", "file", "dateA", T1.toString(), "dateB", T1.toString())),
                status.get("entries"));
    }

    @Test
    @DisplayName("filesync : liste les sous-commandes et route vers chacune")
    void singleEntryPoint() throws IOException {
        Files.createDirectories(work.resolve("A"));
        Files.createDirectories(work.resolve("B"));
        CliRouter router = root("").router();

        assertEquals(ExitCode.OK, router.route(List.of("--help")));
        assertTrue(out.text().startsWith("Usage : filesync <new-profile|sync|syncstat> [options]\nSous-commandes :\n"),
                out.text());
        assertEquals(ExitCode.OK, router.route(List.of("new-profile", "p", "A", "B")));
        assertEquals(ExitCode.OK, router.route(List.of("-q", "sync", "p")));
        assertEquals(ExitCode.INVALID_INPUT, router.route(List.of("synchro", "p")));
        assertTrue(err.text().startsWith("Erreur : sous-commande inconnue : synchro\n"), err.text());
        assertFalse(Files.exists(work.resolve("etat/synchro.sync")));
    }

    @Test
    @DisplayName("côté WebDAV : identifiants lus dans l'environnement, fichier publié avec sa date")
    void webDavSideWithEnvironmentCredentials() throws IOException {
        Path served = Files.createDirectories(work.resolve("serveur"));
        try (WebDavTestServer server = WebDavTestServer.start(served, 0, true).requireBasic("alice", "s3cret")) {
            write("A/f.txt", "publié", T1);
            Map<String, String> environment = Map.of(CompositionRoot.STATE_VARIABLE, "etat",
                    "FILESYNC_WEBDAV_USER", "alice", "FILESYNC_WEBDAV_PASSWORD", "s3cret");
            CliRouter router = CompositionRoot.of(environment, work, new ByteArrayInputStream(new byte[0]),
                    out.stream(), err.stream(), CLOCK).router();

            assertEquals(ExitCode.OK, router.route("new-profile", List.of("p", "A", server.baseUri().toString())));
            assertEquals(ExitCode.OK, router.route("sync", List.of("p")));

            assertEquals("publié", Files.readString(served.resolve("f.txt")));
            assertEquals(FileTime.from(T1), Files.getLastModifiedTime(served.resolve("f.txt")));
            assertEquals("", err.text());
        }
    }

    @Test
    @DisplayName("côté WebDAV sans identifiant : new-profile refuse le côté en disant quoi définir")
    void webDavSideWithoutCredentials() throws IOException {
        Path served = Files.createDirectories(work.resolve("serveur"));
        Files.createDirectories(work.resolve("A"));
        try (WebDavTestServer server = WebDavTestServer.start(served, 0, true).requireBasic("alice", "s3cret")) {
            assertEquals(ExitCode.INVALID_INPUT, run("", "new-profile", "p", "A", server.baseUri().toString()));

            assertTrue(err.text().contains("FILESYNC_WEBDAV_USER"), err.text());
            assertFalse(Files.exists(work.resolve("etat/p.sync")));
        }
    }

    private ExitCode run(String answers, String command, String... arguments) {
        return root(answers).router().route(command, List.of(arguments));
    }

    private CompositionRoot root(String answers) {
        return CompositionRoot.of(Map.of(CompositionRoot.STATE_VARIABLE, "etat"), work,
                new ByteArrayInputStream(answers.getBytes(StandardCharsets.UTF_8)), out.stream(), err.stream(), CLOCK);
    }

    private void write(String path, String content, Instant modified) throws IOException {
        Path file = work.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        Files.setLastModifiedTime(file, FileTime.from(modified));
    }
}
