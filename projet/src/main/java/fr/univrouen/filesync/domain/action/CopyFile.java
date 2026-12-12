package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Objects;

/**
 * Copie un fichier vers l'autre côté en reportant la date de l'original. Le
 * registre retient la date de chaque côté : celle de l'original et celle obtenue sur la copie.
 *
 * @param path     le fichier
 * @param source   le côté d'origine
 * @param metadata date et taille de l'original au moment du parcours
 */
public record CopyFile(RelativePath path, Side source, FileMetadata metadata) implements SyncAction {

    /** Vérifie les composants. */
    public CopyFile {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(metadata, "metadata");
    }

    /**
     * Rend le côté qui reçoit la copie.
     *
     * @return le côté qui reçoit la copie
     */
    public Side target() {
        return source.other();
    }

    @Override
    public ActionResult execute(Replicas replicas) {
        try {
            StoredContent content = new StoredContent(replicas.store(source), path, metadata.size());
            Instant original = metadata.lastModified();
            Instant obtained = replicas.store(target()).write(path, content, original);
            RegistryEntry entry = source == Side.A
                    ? RegistryEntry.file(path, original, obtained)
                    : RegistryEntry.file(path, obtained, original);
            return new ActionResult.Success(this, new RegistryChange.Put(entry));
        } catch (IOException | UncheckedIOException e) {
            return new ActionResult.Failure(this, Failures.describe(e));
        }
    }
}
