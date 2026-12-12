package fr.univrouen.filesync.application.store;

import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Objects;

/**
 * Base des enveloppes d'un côté : chaque opération est transmise au côté
 * enveloppé ; une sous-classe ne redéfinit que celles qu'elle change.
 */
public abstract class FileStoreDecorator implements FileStore {

    private final FileStore delegate;

    /**
     * Enveloppe un côté.
     *
     * @param delegate le côté enveloppé
     */
    protected FileStoreDecorator(FileStore delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Rend le côté enveloppé.
     *
     * @return le côté enveloppé
     */
    protected final FileStore delegate() {
        return delegate;
    }

    @Override
    public DirectoryEntry scan(PathSpecification excluded) throws IOException {
        return delegate.scan(excluded);
    }

    @Override
    public InputStream read(RelativePath path) throws IOException {
        return delegate.read(path);
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
        return delegate.write(path, content, lastModified);
    }

    @Override
    public void delete(RelativePath path) throws IOException {
        delegate.delete(path);
    }

    @Override
    public void createDirectory(RelativePath path) throws IOException {
        delegate.createDirectory(path);
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "[" + delegate + "]";
    }
}
