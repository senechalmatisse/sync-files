package fr.univrouen.filesync.domain.tree;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Dossier de l'arborescence et ses enfants directs.
 *
 * <p>Les enfants sont triés par chemin. Chacun est un enfant direct du dossier, et deux enfants
 * n'ont jamais le même nom.</p>
 *
 * @param path     chemin du dossier, {@link RelativePath#ROOT} pour la racine d'un côté
 * @param children enfants directs
 */
public record DirectoryEntry(RelativePath path, List<FileNode> children) implements FileNode {

    /**
     * Trie et vérifie les enfants.
     *
     * @throws IllegalArgumentException si un enfant n'est pas un enfant direct ou apparaît deux fois
     */
    public DirectoryEntry {
        Objects.requireNonNull(path, "path");
        List<FileNode> sorted = new ArrayList<>(Objects.requireNonNull(children, "children"));
        sorted.sort(Comparator.comparing(FileNode::path));
        for (int i = 0; i < sorted.size(); i++) {
            RelativePath child = sorted.get(i).path();
            if (!child.parent().equals(Optional.of(path))) {
                throw new IllegalArgumentException(child + " n'est pas un enfant direct de \"" + path + "\"");
            }
            if (i > 0 && sorted.get(i - 1).path().equals(child)) {
                throw new IllegalArgumentException("Enfant en double : " + child);
            }
        }
        children = List.copyOf(sorted);
    }

    /**
     * Crée la racine d'un côté.
     *
     * @param children enfants directs de la racine
     * @return la racine d'un côté
     */
    public static DirectoryEntry root(List<? extends FileNode> children) {
        return new DirectoryEntry(RelativePath.ROOT, List.copyOf(children));
    }

    @Override
    public <R> R accept(FileNodeVisitor<R> visitor) {
        return visitor.visitDirectory(this);
    }
}
