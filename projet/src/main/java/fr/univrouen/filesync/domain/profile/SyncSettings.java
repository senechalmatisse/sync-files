package fr.univrouen.filesync.domain.profile;

import fr.univrouen.filesync.domain.filter.GlobSpecification;
import fr.univrouen.filesync.domain.filter.PathSpecification;

import java.util.List;
import java.util.Objects;

/**
 * Réglages d'un profil : motifs d'exclusion et politique de conflit.
 *
 * @param exclusions     motifs glob des chemins à ne pas synchroniser
 * @param conflictPolicy politique de résolution des conflits
 */
public record SyncSettings(List<String> exclusions, ConflictPolicy conflictPolicy) {

    /**
     * Vérifie les composants.
     *
     * @throws IllegalArgumentException si un motif est vide ou mal formé
     */
    public SyncSettings {
        exclusions = List.copyOf(exclusions);
        Objects.requireNonNull(conflictPolicy, "conflictPolicy");
        GlobSpecification.of(exclusions);
    }

    /**
     * Rend les réglages par défaut.
     *
     * @return aucun motif d'exclusion, conflits posés à l'utilisateur
     */
    public static SyncSettings defaults() {
        return new SyncSettings(List.of(), ConflictPolicy.ASK);
    }

    /**
     * Rend la spécification des chemins exclus.
     *
     * @return la spécification des chemins exclus
     */
    public PathSpecification excluded() {
        return exclusions.isEmpty() ? PathSpecification.none() : GlobSpecification.of(exclusions);
    }
}
