package fr.univrouen.filesync.application.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncEvent.StoreAccess.Operation;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.TransientStoreException;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.testsupport.InMemoryFileStore;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Reprise des échecs passagers : la règle, puis l'enveloppe d'un côté.
 */
@DisplayName("Reprise des échecs passagers")
class RetryingFileStoreTest {

    private static final Instant T1 = Instant.parse("2026-01-01T08:00:00Z");

    private final List<Duration> pauses = new ArrayList<>();
    private final RetryPolicy policy = new RetryPolicy(3, Duration.ofSeconds(1), pauses::add);

    @Nested
    @DisplayName("règle de reprise")
    class Policy {

        @Test
        @DisplayName("un échec passager est recommencé après une pause qui double, jusqu'à 3 tentatives")
        void transientFailuresAreRetriedWithDoublingPauses() throws IOException {
            AtomicInteger calls = new AtomicInteger();
            List<String> observed = new ArrayList<>();

            String result = policy.run(() -> {
                if (calls.incrementAndGet() < 3) {
                    throw new TransientStoreException("coupure " + calls.get());
                }
                return "fait";
            }, (attempt, max, pause, cause) -> observed.add(attempt + "/" + max + " " + pause + " " + cause.getMessage()));

            assertEquals("fait", result);
            assertEquals(List.of("2/3 PT1S coupure 1", "3/3 PT2S coupure 2"), observed);
            assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), pauses);
        }

        @Test
        @DisplayName("après la dernière tentative, son échec remonte")
        void lastFailureIsRethrown() {
            AtomicInteger calls = new AtomicInteger();

            TransientStoreException error = assertThrows(TransientStoreException.class, () -> policy.run(() -> {
                throw new TransientStoreException("coupure " + calls.incrementAndGet());
            }, (attempt, max, pause, cause) -> { }));

            assertEquals("coupure 3", error.getMessage());
            assertEquals(2, pauses.size());
        }

        @Test
        @DisplayName("une erreur définitive n'est jamais recommencée")
        void definitiveErrorsAreNotRetried() {
            AtomicInteger calls = new AtomicInteger();
            IOException definitive = new IOException("refusé");

            IOException error = assertThrows(IOException.class, () -> policy.run(() -> {
                calls.incrementAndGet();
                throw definitive;
            }, (attempt, max, pause, cause) -> { }));

            assertSame(definitive, error);
            assertEquals(1, calls.get());
            assertTrue(pauses.isEmpty());
        }

        @Test
        @DisplayName("une pause interrompue arrête la reprise et garde l'interruption")
        void interruptedPauseStops() {
            RetryPolicy interrupted = new RetryPolicy(3, Duration.ofSeconds(1), pause -> {
                throw new InterruptedException();
            });

            InterruptedIOException error = assertThrows(InterruptedIOException.class, () -> interrupted.run(() -> {
                throw new TransientStoreException("coupure");
            }, (attempt, max, pause, cause) -> { }));

            assertTrue(Thread.interrupted(), "l'interruption est rendue au fil");
            assertEquals("coupure", error.getCause().getMessage());
        }

        @Test
        @DisplayName("au moins une tentative, une pause positive ; NONE ne reprend rien")
        void policyIsChecked() {
            assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(0, Duration.ZERO, pause -> { }));
            assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(2, Duration.ofSeconds(-1), pause -> { }));
            assertThrows(TransientStoreException.class, () -> RetryPolicy.NONE.run(() -> {
                throw new TransientStoreException("coupure");
            }, (attempt, max, pause, cause) -> {
                throw new AssertionError("aucune reprise attendue");
            }));
            assertEquals(3, RetryPolicy.standard().maxAttempts());
            assertEquals(Duration.ofSeconds(1), RetryPolicy.standard().firstPause());
        }
    }

    @Nested
    @DisplayName("côté enveloppé")
    class Store {

        private final InMemoryFileStore store = new InMemoryFileStore().file("f.txt", "f", T1);
        private final List<SyncEvent> events = new ArrayList<>();
        private final RetryingFileStore retrying = new RetryingFileStore(store, Side.B, policy, events::add);

        @Test
        @DisplayName("chaque opération est reprise, et chaque reprise publiée avec son côté et sa cause")
        void everyOperationIsRetried() throws IOException {
            store.failTransiently("", 1).failTransiently("f.txt", 2).failTransiently("d", 1).failTransiently("g.txt", 1);

            retrying.scan(PathSpecification.none());
            try (InputStream in = retrying.read(RelativePath.of("f.txt"))) {
                assertEquals("f", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
            retrying.createDirectory(RelativePath.of("d"));
            retrying.write(RelativePath.of("g.txt"), content("g"), T1);
            store.failTransiently("g.txt", 1);
            retrying.delete(RelativePath.of("g.txt"));

            assertTrue(store.isDirectory("d"));
            assertFalse(store.exists("g.txt"));
            assertEquals(List.of(
                    retry(Operation.SCAN, "", 2), retry(Operation.READ, "f.txt", 2), retry(Operation.READ, "f.txt", 3),
                    retry(Operation.CREATE_DIRECTORY, "d", 2), retry(Operation.WRITE, "g.txt", 2),
                    retry(Operation.DELETE, "g.txt", 2)), events);
        }

        @Test
        @DisplayName("une écriture reprise rouvre le contenu, lu en entier par la tentative échouée")
        void retriedWriteReopensTheContent() throws IOException {
            AtomicInteger opened = new AtomicInteger();
            AtomicInteger attempts = new AtomicInteger();
            FileStoreDecorator cutAfterUpload = new FileStoreDecorator(store) {
                @Override
                public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
                    if (attempts.incrementAndGet() == 1) {
                        try (InputStream in = content.open()) {
                            in.readAllBytes();
                        }
                        throw new TransientStoreException("réponse perdue");
                    }
                    return super.write(path, content, lastModified);
                }
            };
            RetryingFileStore retryingCut = new RetryingFileStore(cutAfterUpload, Side.B, policy, events::add);

            retryingCut.write(RelativePath.of("g.txt"), new FileContent() {
                @Override
                public InputStream open() {
                    opened.incrementAndGet();
                    return new ByteArrayInputStream("g".getBytes(StandardCharsets.UTF_8));
                }

                @Override
                public long size() {
                    return 1;
                }
            }, T1);

            assertEquals(Optional.of("g"), store.content("g.txt"));
            assertEquals(2, opened.get());
            assertEquals(2, attempts.get());
        }

        private SyncEvent retry(Operation operation, String path, int attempt) {
            Duration pause = attempt == 2 ? Duration.ofSeconds(1) : Duration.ofSeconds(2);
            return new SyncEvent.Retrying(Side.B, operation, RelativePath.of(path), attempt, 3, pause,
                    "Coupure simulée sur \"" + path + "\"");
        }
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
