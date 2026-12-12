package fr.univrouen.filesync.adapters.replica.webdav;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;

import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.TransientStoreException;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.testsupport.WebDavTestServer;
import fr.univrouen.filesync.testsupport.WebDavTestServer.Logged;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Ce que le contrat du port ne dit pas : requêtes conditionnelles, échecs passagers et délais,
 * authentification, et réponses de serveur incohérentes ou hostiles.
 */
@Tag("webdav")
@DisplayName("Côté WebDAV")
class WebDavFileStoreTest {

    private static final Instant T1 = Instant.parse("2025-03-14T15:09:26Z");
    private static final Instant T2 = Instant.parse("2026-06-01T08:00:00Z");
    private static final WebDavReplicaFactory.Timeouts SHORT =
            new WebDavReplicaFactory.Timeouts(Duration.ofSeconds(2), Duration.ofMillis(300));

    @TempDir
    Path folder;

    private WebDavTestServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = WebDavTestServer.start(folder, 0, true);
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    @Nested
    @DisplayName("écritures et suppressions conditionnelles")
    class Preconditions {

        @Test
        @DisplayName("un fichier nouveau part avec If-None-Match: *, un fichier connu avec son ETag, la date dans X-OC-MTime")
        void writeSendsPreconditionsAndDate() throws IOException {
            FileStore store = open();
            write(store, "f.txt", "v1", T1);
            store.scan(PathSpecification.none());
            server.clearRequests();

            write(store, "f.txt", "v2", T2);

            Logged put = only("PUT");
            assertEquals(Optional.of(Long.toString(T2.getEpochSecond())), put.header("X-OC-MTime"));
            assertEquals(Optional.of(etagOf(2, T1)), put.header("If-Match"));
            assertEquals(Optional.empty(), put.header("If-None-Match"));
            server.clearRequests();
            write(store, "g.txt", "g", T1);
            assertEquals(Optional.of("*"), only("PUT").header("If-None-Match"));
        }

        @Test
        @DisplayName("un fichier modifié sur le serveur depuis le parcours n'est pas écrasé")
        void fileChangedOnServerIsNotOverwritten() throws IOException {
            FileStore store = open();
            write(store, "f.txt", "base", T1);
            store.scan(PathSpecification.none());
            onServer("f.txt", "modifié par un autre", T2);

            IOException error = assertThrows(IOException.class, () -> write(store, "f.txt", "ma version", T1));

            assertTrue(error.getMessage().contains("modifié sur le serveur depuis le parcours"), error.getMessage());
            assertEquals("modifié par un autre", Files.readString(folder.resolve("f.txt")));
        }

        @Test
        @DisplayName("un fichier apparu sur le serveur depuis le parcours n'est pas écrasé")
        void fileCreatedOnServerIsNotOverwritten() throws IOException {
            FileStore store = open();
            store.scan(PathSpecification.none());
            onServer("f.txt", "créé par un autre", T2);

            IOException error = assertThrows(IOException.class, () -> write(store, "f.txt", "ma version", T1));

            assertTrue(error.getMessage().contains("apparu sur le serveur"), error.getMessage());
            assertEquals("créé par un autre", Files.readString(folder.resolve("f.txt")));
        }

        @Test
        @DisplayName("un fichier modifié sur le serveur depuis le parcours n'est pas supprimé")
        void fileChangedOnServerIsNotDeleted() throws IOException {
            FileStore store = open();
            write(store, "f.txt", "base", T1);
            store.scan(PathSpecification.none());
            onServer("f.txt", "modifié par un autre", T2);

            IOException error = assertThrows(IOException.class, () -> store.delete(RelativePath.of("f.txt")));

            assertTrue(error.getMessage().contains("modifié sur le serveur depuis le parcours"), error.getMessage());
            assertTrue(Files.exists(folder.resolve("f.txt")));
        }

        @Test
        @DisplayName("un dossier non vide est refusé avant tout DELETE, qui supprimerait son contenu")
        void nonEmptyCollectionIsRefusedBeforeDelete() throws IOException {
            FileStore store = open();
            store.createDirectory(RelativePath.of("docs"));
            write(store, "docs/f.txt", "f", T1);
            server.clearRequests();

            assertThrows(IOException.class, () -> store.delete(RelativePath.of("docs")));

            assertTrue(server.requests().stream().noneMatch(request -> request.method().equals("DELETE")),
                    server.requests().toString());
            assertTrue(Files.exists(folder.resolve("docs/f.txt")));
        }

        @Test
        @DisplayName("un dossier vide est supprimé sous condition de son ETag")
        void emptyCollectionIsDeletedWithItsEtag() throws IOException {
            FileStore store = open();
            store.createDirectory(RelativePath.of("vide"));
            server.clearRequests();

            store.delete(RelativePath.of("vide"));

            assertFalse(Files.exists(folder.resolve("vide")));
            Logged delete = only("DELETE");
            assertEquals("/vide/", delete.rawPath());
            assertTrue(delete.header("If-Match").isPresent(), "ETag du dossier vide");
        }

        @Test
        @DisplayName("une écriture dont la réponse s'est perdue est reconnue à la tentative suivante")
        void lostResponseIsRecognisedOnRetry() throws IOException {
            FileStore store = open();
            write(store, "f.txt", "v1", T1);
            server.dropNextResponse();

            assertThrows(TransientStoreException.class, () -> write(store, "f.txt", "version 2", T2));
            Instant obtained = write(store, "f.txt", "version 2", T2);

            assertEquals(T2, obtained);
            assertEquals("version 2", read(store, "f.txt"));
        }

        @Test
        @DisplayName("sans réponse perdue, un 412 reste un conflit même si taille et date coïncident")
        void preconditionFailureWithoutLostResponseIsAConflict() throws IOException {
            FileStore store = open();
            store.scan(PathSpecification.none());
            onServer("f.txt", "même", T1);

            assertThrows(IOException.class, () -> write(store, "f.txt", "même", T1));
        }
    }

    @Nested
    @DisplayName("échecs passagers et délais")
    class Transient {

        @Test
        @DisplayName("503 et 429 sont des échecs passagers ; la requête suivante réussit")
        void unavailableServerIsTransient() throws IOException {
            FileStore store = open();
            write(store, "f.txt", "f", T1);
            server.failNext(1, 503);

            TransientStoreException error = assertThrows(TransientStoreException.class, () -> read(store, "f.txt"));
            assertTrue(error.getMessage().contains("503"), error.getMessage());
            server.failNext(1, 429);
            assertThrows(TransientStoreException.class, () -> store.scan(PathSpecification.none()));
            assertEquals("f", read(store, "f.txt"));
        }

        @Test
        @DisplayName("un refus définitif (403) n'est pas un échec passager")
        void forbiddenIsNotTransient() throws IOException {
            FileStore store = open();
            server.failNext(1, 403);

            IOException error = assertThrows(IOException.class, () -> store.createDirectory(RelativePath.of("d")));

            assertFalse(error instanceof TransientStoreException, error.toString());
            assertTrue(error.getMessage().contains("403 (accès interdit)"), error.getMessage());
        }

        @Test
        @DisplayName("un serveur muet est abandonné après le délai d'inactivité")
        void silentServerIsAbandoned() throws IOException {
            FileStore store = open(SHORT);
            server.stallNext(Duration.ofSeconds(3));
            long start = System.nanoTime();

            TransientStoreException error = assertThrows(TransientStoreException.class,
                    () -> store.scan(PathSpecification.none()));

            long elapsed = Duration.ofNanos(System.nanoTime() - start).toMillis();
            assertTrue(error.getMessage().contains("aucune donnée échangée depuis 300 ms"), error.getMessage());
            assertTrue(elapsed < 2_500, "abandon après " + elapsed + " ms");
        }

        @Test
        @DisplayName("un corps qui s'arrête en route est abandonné après le délai d'inactivité")
        void stalledBodyIsAbandoned() throws IOException {
            FileStore store = open(SHORT);
            write(store, "f.txt", "x".repeat(10_000), T1);
            server.stallNextBody(Duration.ofSeconds(3));

            try (InputStream in = store.read(RelativePath.of("f.txt"))) {
                TransientStoreException error = assertThrows(TransientStoreException.class, in::readAllBytes);
                assertTrue(error.getMessage().contains("300 ms"), error.getMessage());
            }
        }

        @Test
        @DisplayName("un serveur arrêté est un échec passager")
        void stoppedServerIsTransient() throws IOException {
            FileStore store = open();
            server.close();

            assertThrows(TransientStoreException.class, () -> store.scan(PathSpecification.none()));
        }
    }

    @Nested
    @DisplayName("authentification")
    class Authentication {

        @Test
        @DisplayName("les identifiants de l'environnement partent dès la première requête")
        void environmentCredentialsArePreemptive() throws IOException {
            server.requireBasic("alice", "mot de passe é");
            CredentialsSource environment = CredentialsSource.fromEnvironment(Map.of(
                    CredentialsSource.USER_VARIABLE, "alice", CredentialsSource.PASSWORD_VARIABLE, "mot de passe é"));

            FileStore store = open(environment, CredentialsSource.NONE, WebDavReplicaFactory.Timeouts.STANDARD);
            write(store, "f.txt", "f", T1);

            assertTrue(server.requests().stream().allMatch(request -> request.header("Authorization").isPresent()),
                    "chaque requête porte Authorization, la première comprise");
        }

        @Test
        @DisplayName("l'invite n'est consultée qu'après un refus 401, une fois par serveur")
        void promptIsAskedOnceAfterA401() throws IOException {
            server.requireBasic("bob", "secret");
            List<URI> asked = new ArrayList<>();
            CredentialsSource prompt = location -> {
                asked.add(location);
                return Optional.of(new PasswordAuthentication("bob", "secret".toCharArray()));
            };
            WebDavReplicaFactory factory =
                    new WebDavReplicaFactory(CredentialsSource.NONE, prompt, WebDavReplicaFactory.Timeouts.STANDARD);

            FileStore first = factory.openStore(SideLocation.of(server.baseUri()));
            write(first, "f.txt", "f", T1);
            Files.createDirectories(folder.resolve("autre"));
            factory.openStore(SideLocation.of(server.baseUri().resolve("autre/"))).scan(PathSpecification.none());

            assertEquals(List.of(server.baseUri()), asked);
            assertEquals(Optional.empty(), server.requests().get(0).header("Authorization"));
        }

        @Test
        @DisplayName("sans identifiant, l'erreur dit quelles variables définir")
        void missingCredentialsAreExplained() {
            server.requireBasic("alice", "secret");

            IOException error = assertThrows(IOException.class, WebDavFileStoreTest.this::open);

            assertTrue(error.getMessage().contains(CredentialsSource.USER_VARIABLE), error.getMessage());
            assertFalse(error instanceof TransientStoreException);
        }

        @Test
        @DisplayName("des identifiants refusés ne sont pas redemandés")
        void rejectedCredentialsAreFinal() {
            server.requireBasic("alice", "secret");
            AtomicInteger prompts = new AtomicInteger();
            CredentialsSource wrong = location -> Optional.of(new PasswordAuthentication("alice", "faux".toCharArray()));
            CredentialsSource prompt = location -> {
                prompts.incrementAndGet();
                return Optional.empty();
            };

            IOException error = assertThrows(IOException.class,
                    () -> open(wrong, prompt, WebDavReplicaFactory.Timeouts.STANDARD));

            assertTrue(error.getMessage().contains("identifiants refusés"), error.getMessage());
            assertEquals(0, prompts.get());
            assertEquals(1, server.requests().size(), "aucun nouvel essai avec les mêmes identifiants");
        }

        @Test
        @DisplayName("les identifiants ne partent en clair que vers la machine locale")
        void credentialsAreNeverSentInClearToAnotherMachine() {
            assertTrue(WebDavClient.mayAuthenticate(URI.create("https://cloud.example.org/dav/")));
            assertTrue(WebDavClient.mayAuthenticate(URI.create("http://127.0.0.1:8080/")));
            assertTrue(WebDavClient.mayAuthenticate(URI.create("http://localhost/")));
            assertTrue(WebDavClient.mayAuthenticate(URI.create("http://[::1]:8080/")));
            assertFalse(WebDavClient.mayAuthenticate(URI.create("http://cloud.example.org/dav/")));
            assertFalse(WebDavClient.mayAuthenticate(URI.create("http://127.example.org/")));
            assertFalse(WebDavClient.mayAuthenticate(URI.create("http://192.168.1.10/")));
        }

        @Test
        @DisplayName("l'environnement ne fournit des identifiants que si les deux variables sont définies")
        void environmentNeedsBothVariables() {
            URI any = URI.create("https://cloud.example.org/");
            assertTrue(CredentialsSource.fromEnvironment(Map.of(CredentialsSource.USER_VARIABLE, "alice"))
                    .credentialsFor(any).isEmpty());
            assertTrue(CredentialsSource.fromEnvironment(Map.of(CredentialsSource.USER_VARIABLE, " ",
                    CredentialsSource.PASSWORD_VARIABLE, "x")).credentialsFor(any).isEmpty());
            PasswordAuthentication found = CredentialsSource.fromEnvironment(Map.of(CredentialsSource.USER_VARIABLE,
                    "alice", CredentialsSource.PASSWORD_VARIABLE, "s3cret")).credentialsFor(any).orElseThrow();
            assertEquals("alice", found.getUserName());
            assertEquals("s3cret", new String(found.getPassword()));
        }
    }

    @Nested
    @DisplayName("ouverture et réponses incohérentes")
    class Responses {

        @Test
        @DisplayName("une collection absente du serveur est signalée à l'ouverture")
        void missingCollectionFailsAtOpening() {
            assertThrows(NoSuchFileException.class, () -> new WebDavReplicaFactory(CredentialsSource.NONE,
                    CredentialsSource.NONE, WebDavReplicaFactory.Timeouts.STANDARD)
                    .openStore(SideLocation.of(server.baseUri().resolve("absente/"))));
        }

        @Test
        @DisplayName("la fabrique prend http: et https:, compare les dates à la seconde")
        void factorySupportsHttpAndHttps() {
            WebDavReplicaFactory factory = new WebDavReplicaFactory(CredentialsSource.NONE, CredentialsSource.NONE,
                    WebDavReplicaFactory.Timeouts.STANDARD);
            assertTrue(factory.supports(SideLocation.of(URI.create("https://cloud.example.org/dav/"))));
            assertTrue(factory.supports(SideLocation.of(URI.create("http://127.0.0.1:8080/"))));
            assertFalse(factory.supports(SideLocation.of(folder.toUri())));
            assertTrue(factory.changeDetector().sameDate(T1.plusMillis(999), T1));
        }

        @Test
        @DisplayName("une redirection n'est pas suivie : l'erreur dit où elle mène")
        void redirectIsNotFollowed() throws IOException {
            try (Canned canned = new Canned(301, Map.of("Location", "https://ailleurs.example.org/dav/"), "")) {
                IOException error = assertThrows(IOException.class, () -> canned.open());

                assertTrue(error.getMessage().contains("301 (redirection non suivie) vers https://ailleurs.example.org/dav/"),
                        error.getMessage());
                assertEquals(1, canned.requests.get());
            }
        }

        @Test
        @DisplayName("un DOCTYPE dans la réponse est refusé, ses entités ne sont jamais lues")
        void doctypeIsRefused() throws IOException {
            String body = "<?xml version=\"1.0\"?><!DOCTYPE d:multistatus [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                    + "<d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>/&x;</d:href></d:response></d:multistatus>";
            try (Canned canned = new Canned(207, Map.of(), body)) {
                IOException error = assertThrows(IOException.class, () -> canned.open());

                assertTrue(error.getMessage().contains("illisible"), error.getMessage());
            }
        }

        @Test
        @DisplayName("un href hors de la collection interrogée est refusé")
        void hrefOutsideTheCollectionIsRefused() throws IOException {
            String body = "<d:multistatus xmlns:d=\"DAV:\">" + collection("/") + collection("/../etc/")
                    + "</d:multistatus>";
            try (Canned canned = new Canned(207, Map.of(), body)) {
                IOException error = assertThrows(IOException.class, () -> canned.open());

                assertTrue(error.getMessage().contains("segment refusé"), error.getMessage());
            }
            body = "<d:multistatus xmlns:d=\"DAV:\">" + collection("/") + collection("/ailleurs/x/") + "</d:multistatus>";
            try (Canned canned = new Canned(207, Map.of(), body)) {
                IOException error = assertThrows(IOException.class, () -> canned.open());

                assertTrue(error.getMessage().contains("hors de la ressource demandée"), error.getMessage());
            }
            String self = "<d:multistatus xmlns:d=\"DAV:\">" + collection("/dav/") + "</d:multistatus>";
            body = "<d:multistatus xmlns:d=\"DAV:\">" + collection("/dav/") + file("/autre/x.txt") + "</d:multistatus>";
            try (Canned canned = new Canned(207, Map.of(), self, body)) {
                FileStore store = canned.open("dav/");

                IOException error = assertThrows(IOException.class, () -> store.scan(PathSpecification.none()));

                assertTrue(error.getMessage().contains("hors de la ressource demandée"), error.getMessage());
            }
        }

        @Test
        @DisplayName("une URL qui n'est pas une collection est refusée à l'ouverture")
        void fileIsNotACollection() throws IOException {
            onServer("f.txt", "f", T1);

            IOException error = assertThrows(IOException.class, () -> new WebDavReplicaFactory(CredentialsSource.NONE,
                    CredentialsSource.NONE, WebDavReplicaFactory.Timeouts.STANDARD)
                    .openStore(SideLocation.of(server.baseUri().resolve("f.txt/"))));

            assertTrue(error.getMessage().contains("n'est pas une collection"), error.getMessage());
        }

        @Test
        @DisplayName("un nom que le chemin relatif refuse arrête le parcours avec un message clair")
        void unsynchronisableNameStopsTheScan() throws IOException {
            String body = "<d:multistatus xmlns:d=\"DAV:\">" + collection("/") + file("/a%01b") + "</d:multistatus>";
            try (Canned canned = new Canned(207, Map.of(), "<d:multistatus xmlns:d=\"DAV:\">" + collection("/")
                    + "</d:multistatus>", body)) {
                FileStore store = canned.open();

                IOException error = assertThrows(IOException.class, () -> store.scan(PathSpecification.none()));

                assertTrue(error.getMessage().contains("renommez-le"), error.getMessage());
            }
        }

        private static String file(String href) {
            return "<d:response><d:href>" + href + "</d:href><d:propstat><d:prop><d:resourcetype/>"
                    + "<d:getcontentlength>1</d:getcontentlength>"
                    + "<d:getlastmodified>Sun, 06 Nov 1994 08:49:37 GMT</d:getlastmodified></d:prop>"
                    + "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>";
        }

        private static String collection(String href) {
            return "<d:response><d:href>" + href + "</d:href><d:propstat><d:prop><d:resourcetype><d:collection/>"
                    + "</d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>";
        }
    }

    // outils

    private FileStore open() throws IOException {
        return open(WebDavReplicaFactory.Timeouts.STANDARD);
    }

    private FileStore open(WebDavReplicaFactory.Timeouts timeouts) throws IOException {
        return open(CredentialsSource.NONE, CredentialsSource.NONE, timeouts);
    }

    private FileStore open(CredentialsSource known, CredentialsSource prompt, WebDavReplicaFactory.Timeouts timeouts)
            throws IOException {
        return new WebDavReplicaFactory(known, prompt, timeouts).openStore(SideLocation.of(server.baseUri()));
    }

    private Logged only(String method) {
        List<Logged> found = server.requests().stream().filter(request -> request.method().equals(method)).toList();
        assertEquals(1, found.size(), server.requests().toString());
        return found.get(0);
    }

    private void onServer(String path, String content, Instant modified) throws IOException {
        Path file = folder.resolve(path);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(modified));
    }

    private static String etagOf(long size, Instant modified) {
        return "\"" + size + "-" + modified.toEpochMilli() + "\"";
    }

    private static Instant write(FileStore store, String path, String text, Instant date) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return store.write(RelativePath.of(path), new FileContent() {
            @Override
            public InputStream open() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public long size() {
                return bytes.length;
            }
        }, date);
    }

    private static String read(FileStore store, String path) throws IOException {
        try (InputStream in = store.read(RelativePath.of(path))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Serveur qui donne toujours la même réponse : redirection, XML hostile ou incohérent. */
    private static final class Canned implements AutoCloseable {

        private final HttpServer http;
        private final AtomicInteger requests = new AtomicInteger();

        Canned(int status, Map<String, String> headers, String body) throws IOException {
            this(status, headers, body, body);
        }

        /** Corps différent selon l'en-tête Depth : 0 à l'ouverture, 1 pour le parcours. */
        Canned(int status, Map<String, String> headers, String depth0, String depth1) throws IOException {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            http.createContext("/", exchange -> {
                try (exchange) {
                    requests.incrementAndGet();
                    exchange.getRequestBody().readAllBytes();
                    String body = "1".equals(exchange.getRequestHeaders().getFirst("Depth")) ? depth1 : depth0;
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    headers.forEach(exchange.getResponseHeaders()::set);
                    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
                    if (bytes.length > 0) {
                        try (OutputStream out = exchange.getResponseBody()) {
                            out.write(bytes);
                        }
                    }
                }
            });
            http.start();
        }

        FileStore open() throws IOException {
            return open("");
        }

        FileStore open(String path) throws IOException {
            return new WebDavReplicaFactory(CredentialsSource.NONE, CredentialsSource.NONE,
                    WebDavReplicaFactory.Timeouts.STANDARD).openStore(SideLocation.of(
                    URI.create("http://127.0.0.1:" + http.getAddress().getPort() + "/" + path)));
        }

        @Override
        public void close() {
            http.stop(0);
        }
    }
}
