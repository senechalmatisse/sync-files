package fr.univrouen.filesync.domain.port;

import fr.univrouen.filesync.domain.state.Side;

import java.util.Objects;

/**
 * Les deux côtés ouverts d'un profil, sur lesquels s'exécutent les actions du plan.
 *
 * @param a le côté A
 * @param b le côté B
 */
public record Replicas(FileStore a, FileStore b) {

    /** Vérifie les deux côtés. */
    public Replicas {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
    }

    /**
     * Rend le côté demandé.
     *
     * @param side un côté
     * @return l'accès à ce côté
     */
    public FileStore store(Side side) {
        return side == Side.A ? a : b;
    }
}
