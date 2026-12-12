package fr.univrouen.filesync.application.store;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncEvent.StoreAccess.Operation;
import fr.univrouen.filesync.application.event.SyncListener;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.TransientStoreException;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Objects;

/**
 * Reprise des opérations d'un côté : une opération qui échoue pour une raison
 * passagère ({@link TransientStoreException}) est recommencée selon une {@link RetryPolicy} ;
 * chaque reprise est publiée à l'écouteur ({@link SyncEvent.Retrying}).
 *
 * <p>Une écriture recommencée rouvre le contenu ({@link FileContent#open()}) : le côté enveloppé
 * l'ouvre à chaque appel. Le côté enveloppé rend chaque opération sûre à recommencer : par exemple,
 * le côté WebDAV reconnaît sa propre écriture quand la première tentative a abouti sans qu'il ait
 * reçu la réponse. Une lecture n'est reprise que jusqu'à l'ouverture du flux : une coupure pendant
 * la copie fait échouer l'action, que la synchronisation suivante refera.</p>
 */
public final class RetryingFileStore extends FileStoreDecorator {

    private final Side side;
    private final RetryPolicy policy;
    private final SyncListener listener;

    /**
     * Enveloppe un côté pour reprendre ses échecs passagers.
     *
     * @param delegate le côté dont les opérations sont reprises
     * @param side     son nom dans les événements
     * @param policy   la règle de reprise
     * @param listener l'écouteur prévenu de chaque reprise
     */
    public RetryingFileStore(FileStore delegate, Side side, RetryPolicy policy, SyncListener listener) {
        super(delegate);
        this.side = Objects.requireNonNull(side, "side");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    @Override
    public DirectoryEntry scan(PathSpecification excluded) throws IOException {
        return run(Operation.SCAN, RelativePath.ROOT, () -> super.scan(excluded));
    }

    @Override
    public InputStream read(RelativePath path) throws IOException {
        return run(Operation.READ, path, () -> super.read(path));
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
        return run(Operation.WRITE, path, () -> super.write(path, content, lastModified));
    }

    @Override
    public void delete(RelativePath path) throws IOException {
        run(Operation.DELETE, path, () -> {
            super.delete(path);
            return null;
        });
    }

    @Override
    public void createDirectory(RelativePath path) throws IOException {
        run(Operation.CREATE_DIRECTORY, path, () -> {
            super.createDirectory(path);
            return null;
        });
    }

    private <T> T run(Operation operation, RelativePath path, RetryPolicy.Attempt<T> attempt) throws IOException {
        return policy.run(attempt, (number, maxAttempts, pause, cause) -> listener.on(
                new SyncEvent.Retrying(side, operation, path, number, maxAttempts, pause, reason(cause))));
    }

    /**
     * Décrit un échec passager.
     *
     * @param cause un échec passager
     * @return sa description, pour l'utilisateur
     */
    public static String reason(TransientStoreException cause) {
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }
}
