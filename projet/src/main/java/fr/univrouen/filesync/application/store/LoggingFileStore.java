package fr.univrouen.filesync.application.store;

import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncEvent.StoreAccess.Operation;
import fr.univrouen.filesync.application.event.SyncListener;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Objects;

/**
 * Journal des opérations d'un côté : chaque opération est publiée à l'écouteur, avant
 * d'être transmise au côté enveloppé, sous forme d'événement {@link SyncEvent.StoreAccess}.
 * L'affichage détaillé ({@code --verbose}) les montre ; les autres écouteurs les ignorent.
 *
 * <p>Après une écriture, le journal compare la date obtenue à la date demandée, à la seconde
 * près : un écart est publié ({@link SyncEvent.DateNotKept}), le bilan le compte.</p>
 */
public final class LoggingFileStore extends FileStoreDecorator {

    private final Side side;
    private final SyncListener listener;

    /**
     * Enveloppe un côté pour publier chacune de ses opérations.
     *
     * @param delegate le côté journalisé
     * @param side     son nom dans le journal
     * @param listener l'écouteur qui reçoit chaque opération
     */
    public LoggingFileStore(FileStore delegate, Side side, SyncListener listener) {
        super(delegate);
        this.side = Objects.requireNonNull(side, "side");
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    @Override
    public DirectoryEntry scan(PathSpecification excluded) throws IOException {
        publish(Operation.SCAN, RelativePath.ROOT);
        return super.scan(excluded);
    }

    @Override
    public InputStream read(RelativePath path) throws IOException {
        publish(Operation.READ, path);
        return super.read(path);
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
        publish(Operation.WRITE, path);
        Instant obtained = super.write(path, content, lastModified);
        if (obtained.getEpochSecond() != lastModified.getEpochSecond()) {
            listener.on(new SyncEvent.DateNotKept(side, path, lastModified, obtained));
        }
        return obtained;
    }

    @Override
    public void delete(RelativePath path) throws IOException {
        publish(Operation.DELETE, path);
        super.delete(path);
    }

    @Override
    public void createDirectory(RelativePath path) throws IOException {
        publish(Operation.CREATE_DIRECTORY, path);
        super.createDirectory(path);
    }

    private void publish(Operation operation, RelativePath path) {
        listener.on(new SyncEvent.StoreAccess(side, operation, path));
    }
}
