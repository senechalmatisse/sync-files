package fr.univrouen.filesync.domain.tree;

import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.Objects;

/**
 * Fichier régulier de l'arborescence : la feuille du Composite.
 *
 * @param path     chemin du fichier, jamais la racine
 * @param metadata date et taille du fichier
 */
public record FileEntry(RelativePath path, FileMetadata metadata) implements FileNode {

    /**
     * Vérifie les composants.
     *
     * @throws IllegalArgumentException si le chemin est la racine
     */
    public FileEntry {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(metadata, "metadata");
        if (path.isRoot()) {
            throw new IllegalArgumentException("La racine est un dossier, pas un fichier");
        }
    }

    @Override
    public <R> R accept(FileNodeVisitor<R> visitor) {
        return visitor.visitFile(this);
    }
}
