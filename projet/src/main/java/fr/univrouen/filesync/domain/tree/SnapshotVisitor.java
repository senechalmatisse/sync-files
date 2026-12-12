package fr.univrouen.filesync.domain.tree;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Visiteur concret qui aplatit une arborescence en {@link Snapshot}. Un visiteur sert une fois :
 * il accumule les éléments visités.
 */
public final class SnapshotVisitor implements FileNodeVisitor<Void> {

    private final SortedMap<RelativePath, FileNode> nodes = new TreeMap<>();

    /** Crée un visiteur qui n'a encore rien visité. */
    public SnapshotVisitor() {
        // aucun élément visité
    }

    @Override
    public Void visitFile(FileEntry file) {
        nodes.put(file.path(), file);
        return null;
    }

    @Override
    public Void visitDirectory(DirectoryEntry directory) {
        if (!directory.path().isRoot()) {
            nodes.put(directory.path(), directory);
        }
        for (FileNode child : directory.children()) {
            child.accept(this);
        }
        return null;
    }

    /**
     * Rend l'instantané des éléments visités.
     *
     * @return l'instantané des éléments visités
     */
    public Snapshot snapshot() {
        return new Snapshot(new TreeMap<>(nodes));
    }
}
