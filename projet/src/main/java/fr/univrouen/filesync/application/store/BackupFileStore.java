package fr.univrouen.filesync.application.store;

import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.Snapshot;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Sauvegarde avant écrasement (option {@code --backup}) : avant qu'un fichier
 * soit remplacé ou supprimé, sa version précédente est copiée, avec sa date, dans
 * {@code .filesync-backup/<horodatage>/} à la racine du même côté. Ce dossier n'est jamais
 * synchronisé. Si la sauvegarde échoue, le fichier n'est ni remplacé ni supprimé.
 */
public final class BackupFileStore extends FileStoreDecorator {

    /** Dossier des sauvegardes, à la racine de chaque côté. */
    public static final String FOLDER = ".filesync-backup";

    private final Snapshot before;
    private final RelativePath backupRoot;
    private final Set<RelativePath> savedDirectories = new HashSet<>();
    private final Set<RelativePath> saved = new HashSet<>();

    /**
     * Enveloppe un côté pour sauvegarder ce qu'un sync remplace ou supprime.
     *
     * @param delegate le côté
     * @param before   son contenu au début du sync : dit quels fichiers existent, avec leur date
     * @param stamp    horodatage du sync, nom du sous-dossier de sauvegarde, par exemple
     *                 {@code 2026-12-10T14-03-22Z}
     */
    public BackupFileStore(FileStore delegate, Snapshot before, String stamp) {
        super(delegate);
        this.before = Objects.requireNonNull(before, "before");
        this.backupRoot = RelativePath.of(FOLDER).resolve(stamp);
    }

    /**
     * Rend le dossier de sauvegarde de ce sync.
     *
     * @return le dossier de sauvegarde de ce sync, à la racine du côté
     */
    public RelativePath backupRoot() {
        return backupRoot;
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
        backUp(path);
        return super.write(path, content, lastModified);
    }

    @Override
    public void delete(RelativePath path) throws IOException {
        backUp(path);
        super.delete(path);
    }

    private void backUp(RelativePath path) throws IOException {
        if (!(before.node(path).orElse(null) instanceof FileEntry file) || saved.contains(path)) {
            return;   // fichier nouveau, dossier, ou déjà sauvegardé pendant ce sync
        }
        RelativePath copy = RelativePath.of(backupRoot.value() + "/" + path.value());
        createDirectories(copy.parent().orElseThrow());
        FileContent previous = new FileContent() {
            @Override
            public InputStream open() throws IOException {
                return delegate().read(path);
            }

            @Override
            public long size() {
                return file.metadata().size();
            }
        };
        delegate().write(copy, previous, file.metadata().lastModified());
        saved.add(path);   // seulement une fois la copie faite : un nouvel essai sauvegarde encore
    }

    private void createDirectories(RelativePath directory) throws IOException {
        if (directory.isRoot() || savedDirectories.contains(directory)) {
            return;
        }
        createDirectories(directory.parent().orElseThrow());
        delegate().createDirectory(directory);
        savedDirectories.add(directory);
    }
}
