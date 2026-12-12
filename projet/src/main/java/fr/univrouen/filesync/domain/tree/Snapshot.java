package fr.univrouen.filesync.domain.tree;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Instantané d'un côté : chaque élément de son arborescence, indexé par chemin, racine exclue.
 * C'est l'état figé sur lequel la synchronisation décide, sans relire le disque.
 */
public final class Snapshot {

    private static final Snapshot EMPTY = new Snapshot(new TreeMap<>());

    private final SortedMap<RelativePath, FileNode> nodes;

    Snapshot(SortedMap<RelativePath, FileNode> nodes) {
        this.nodes = Collections.unmodifiableSortedMap(nodes);
    }

    /**
     * Crée l'instantané d'un côté.
     *
     * @param root la racine d'un côté, telle que la rend un parcours
     * @return l'instantané de toute l'arborescence
     */
    public static Snapshot of(DirectoryEntry root) {
        SnapshotVisitor visitor = new SnapshotVisitor();
        root.accept(visitor);
        return visitor.snapshot();
    }

    /**
     * Rend l'instantané d'un côté vide.
     *
     * @return l'instantané d'un côté vide
     */
    public static Snapshot empty() {
        return EMPTY;
    }

    /**
     * Rend l'élément d'un chemin, s'il existe.
     *
     * @param path un chemin
     * @return l'élément à ce chemin, vide s'il n'existe pas de ce côté
     */
    public Optional<FileNode> node(RelativePath path) {
        return Optional.ofNullable(nodes.get(path));
    }

    /**
     * Rend les chemins présents.
     *
     * @return les chemins présents, triés
     */
    public Set<RelativePath> paths() {
        return nodes.keySet();
    }

    /**
     * Rend le nombre d'éléments.
     *
     * @return le nombre d'éléments
     */
    public int size() {
        return nodes.size();
    }

    /**
     * Indique si le côté est vide.
     *
     * @return {@code true} si le côté est vide
     */
    public boolean isEmpty() {
        return nodes.isEmpty();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Snapshot snapshot && nodes.equals(snapshot.nodes);
    }

    @Override
    public int hashCode() {
        return nodes.hashCode();
    }

    @Override
    public String toString() {
        return "Snapshot" + nodes.keySet();
    }
}
