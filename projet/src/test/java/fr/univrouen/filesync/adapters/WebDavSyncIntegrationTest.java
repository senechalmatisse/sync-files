package fr.univrouen.filesync.adapters;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.adapters.replica.local.LocalReplicaFactory;
import fr.univrouen.filesync.adapters.replica.webdav.CredentialsSource;
import fr.univrouen.filesync.adapters.replica.webdav.WebDavReplicaFactory;
import fr.univrouen.filesync.adapters.storage.SyncFileRepository;
import fr.univrouen.filesync.application.event.SyncSummary;
import fr.univrouen.filesync.application.store.RetryPolicy;
import fr.univrouen.filesync.application.usecase.SyncOptions;
import fr.univrouen.filesync.application.usecase.Synchronize;
import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.testsupport.WebDavTestServer;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Le cas d'usage « synchroniser » sur des côtés WebDAV réels : A sur un
 * serveur et B local, puis les deux côtés sur deux serveurs. Le sens local vers WebDAV est joué par
 * les scénarios S12 et S13.
 */
@Tag("integration")
@Tag("webdav")
@DisplayName("Intégration : côtés WebDAV")
class WebDavSyncIntegrationTest {

    private static final Instant PAST = Instant.parse("2025-01-01T10:00:00Z");
    private static final Instant LATER_PAST = Instant.parse("2025-05-01T10:00:00Z");
    private static final Instant FUTURE = Instant.parse("2030-01-01T10:00:00.789Z");
    private static final ProfileName NAME = new ProfileName("p");

    @TempDir
    Path folder;

    private WebDavTestServer keeping;
    private WebDavTestServer dating;
    private SyncFileRepository repository;
    private Synchronize synchronize;

    @BeforeEach
    void startServers() throws IOException {
        keeping = WebDavTestServer.start(Files.createDirectories(folder.resolve("nextcloud")), 0, true);
        dating = WebDavTestServer.start(Files.createDirectories(folder.resolve("apache")), 0, false)
                .redirectCollectionsWithoutSlash();
        repository = new SyncFileRepository(Files.createDirectories(folder.resolve("etat")));
        ReplicaFactories factories = ReplicaFactories.of(new LocalReplicaFactory(),
                new WebDavReplicaFactory(CredentialsSource.NONE, CredentialsSource.NONE,
                        WebDavReplicaFactory.Timeouts.STANDARD));
        synchronize = new Synchronize(repository, factories, conflict -> Optional.empty(), event -> { },
                Clock.fixed(Instant.parse("2026-12-11T12:00:00Z"), ZoneOffset.UTC), RetryPolicy.NONE);
    }

    @AfterEach
    void stopServers() {
        keeping.close();
        dating.close();
    }

    @Test
    @DisplayName("A sur un serveur, B local : arborescence, modifications et suppressions dans les deux sens")
    void serverToLocalBothWays() throws IOException {
        Path server = keeping.root();
        Path b = Files.createDirectories(folder.resolve("B"));
        write(server.resolve("docs/sub/x.txt"), "x", PAST);
        write(server.resolve("a.txt"), "a", LATER_PAST);
        Files.createDirectories(server.resolve("vide"));
        create(keeping.baseUri(), b.toUri());

        sync();

        assertEquals("x", Files.readString(b.resolve("docs/sub/x.txt")));
        assertEquals(PAST, modified(b.resolve("docs/sub/x.txt")), "date du serveur reportée sur la copie locale");
        assertTrue(Files.isDirectory(b.resolve("vide")));
        assertEquals(0, sync().changes(), "second sync sans action");

        write(b.resolve("a.txt"), "a modifié dans B", FUTURE);
        Files.delete(server.resolve("docs/sub/x.txt"));
        Files.delete(server.resolve("vide"));
        SyncSummary summary = sync();

        assertEquals("a modifié dans B", Files.readString(server.resolve("a.txt")));
        assertEquals(FUTURE.truncatedTo(ChronoUnit.SECONDS), modified(server.resolve("a.txt")),
                "X-OC-MTime appliqué, à la seconde");
        assertFalse(Files.exists(b.resolve("docs/sub/x.txt")));
        assertFalse(Files.exists(b.resolve("vide")));
        assertTrue(summary.failures().isEmpty(), summary.failures().toString());
        assertEquals(0, summary.datesNotKept());
        assertEquals(0, sync().changes(), "la date tronquée à la seconde ne fait pas recopier le fichier");
    }

    @Test
    @DisplayName("les deux côtés sur des serveurs : copie de serveur à serveur ; dates non gardées comptées")
    void serverToServer() throws IOException {
        Path source = keeping.root();
        byte[] large = "0123456789abcdef".repeat(16_384).getBytes(StandardCharsets.UTF_8);
        Files.createDirectories(source.resolve("d"));
        Files.write(source.resolve("d/gros.bin"), large);
        Files.setLastModifiedTime(source.resolve("d/gros.bin"), FileTime.from(PAST));
        write(source.resolve("notes & co.txt"), "esperluette et espaces", LATER_PAST);
        create(keeping.baseUri(), dating.baseUri());

        SyncSummary first = sync();

        assertTrue(first.failures().isEmpty(), first.failures().toString());
        assertEquals(2, first.copied());
        assertEquals(2, first.datesNotKept(), "ce serveur ignore X-OC-MTime");
        assertArrayEquals(large, Files.readAllBytes(dating.root().resolve("d/gros.bin")));
        assertEquals("esperluette et espaces", Files.readString(dating.root().resolve("notes & co.txt")));
        assertEquals(0, sync().changes(), "les deux dates du registre évitent toute recopie");
    }

    private void create(URI sideA, URI sideB) throws IOException {
        repository.create(Profile.builder().name(NAME.value()).sideA(sideA).sideB(sideB).build());
    }

    private SyncSummary sync() throws IOException {
        return synchronize.execute(NAME, SyncOptions.defaults());
    }

    private static void write(Path file, String content, Instant date) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(date));
    }

    private static Instant modified(Path file) throws IOException {
        return Files.getLastModifiedTime(file).toInstant();
    }
}
