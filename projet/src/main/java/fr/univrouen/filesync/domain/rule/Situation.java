package fr.univrouen.filesync.domain.rule;

import fr.univrouen.filesync.domain.change.FileStatus;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.util.Objects;
import java.util.Optional;

/**
 * État figé d'un chemin, sur lequel les règles décident : l'élément de chaque côté, l'entrée du
 * registre, le symbole de chaque côté et l'égalité des dates de A et de B.
 *
 * @param path      le chemin
 * @param nodeA     l'élément du côté A, vide s'il est absent
 * @param nodeB     l'élément du côté B, vide s'il est absent
 * @param recorded  l'entrée du registre, vide s'il n'y en a pas
 * @param statusA   le symbole du côté A
 * @param statusB   le symbole du côté B
 * @param sameDates {@code true} si A et B ont la même date (deux dossiers : toujours vrai)
 */
public record Situation(RelativePath path, Optional<FileNode> nodeA, Optional<FileNode> nodeB,
                        Optional<RegistryEntry> recorded, FileStatus statusA, FileStatus statusB,
                        boolean sameDates) {

    /** Vérifie les composants. */
    public Situation {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(nodeA, "nodeA");
        Objects.requireNonNull(nodeB, "nodeB");
        Objects.requireNonNull(recorded, "recorded");
        Objects.requireNonNull(statusA, "statusA");
        Objects.requireNonNull(statusB, "statusB");
    }

    /**
     * Rend l'élément d'un côté, s'il existe.
     *
     * @param side un côté
     * @return l'élément de ce côté, vide s'il est absent
     */
    public Optional<FileNode> node(Side side) {
        return side == Side.A ? nodeA : nodeB;
    }

    /**
     * Rend le symbole d'un côté.
     *
     * @param side un côté
     * @return le symbole de ce côté
     */
    public FileStatus status(Side side) {
        return side == Side.A ? statusA : statusB;
    }

    /**
     * Indique si un fichier d'un côté fait face à un dossier de l'autre.
     *
     * @return {@code true} si un fichier d'un côté fait face à un dossier de l'autre
     */
    public boolean typeMismatch() {
        return nodeA.isPresent() && nodeB.isPresent()
                && (nodeA.get() instanceof DirectoryEntry) != (nodeB.get() instanceof DirectoryEntry);
    }

    /**
     * Indique si le chemin désigne un dossier.
     *
     * @return {@code true} si le chemin désigne un dossier : d'après un côté où il existe, sinon
     *         d'après le registre
     */
    public boolean isDirectory() {
        return nodeA.or(() -> nodeB)
                .map(node -> node instanceof DirectoryEntry)
                .orElseGet(() -> recorded.map(RegistryEntry::isDirectory).orElse(false));
    }

    /**
     * Rend la date et la taille d'un fichier d'un côté.
     *
     * @param side un côté où le chemin est un fichier
     * @return la date et la taille de ce fichier
     * @throws IllegalStateException si ce côté n'a pas de fichier à ce chemin
     */
    public FileMetadata metadata(Side side) {
        if (node(side).orElse(null) instanceof FileEntry file) {
            return file.metadata();
        }
        throw new IllegalStateException("Pas de fichier " + path + " du côté " + side);
    }
}
