package fr.univrouen.filesync.domain.state;

import java.time.Instant;
import java.util.Objects;

/**
 * Ce que la synchronisation lit d'un fichier : sa date de dernière modification, seule base des
 * comparaisons, et sa taille, affichée et vérifiée après une copie.
 *
 * @param lastModified date de dernière modification
 * @param size         taille en octets
 */
public record FileMetadata(Instant lastModified, long size) {

    /**
     * Vérifie les composants.
     *
     * @throws IllegalArgumentException si la taille est négative
     */
    public FileMetadata {
        Objects.requireNonNull(lastModified, "lastModified");
        if (size < 0) {
            throw new IllegalArgumentException("Taille négative : " + size);
        }
    }
}
