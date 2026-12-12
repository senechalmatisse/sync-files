package fr.univrouen.filesync.domain.change;

import java.time.Instant;

/**
 * Façon de comparer deux dates de modification : exactement en local, à la seconde
 * pour un côté WebDAV, dont l'en-tête Last-Modified n'a pas de fraction de seconde.
 * Chaque fabrique de côté fournit la sienne.
 */
@FunctionalInterface
public interface ChangeDetector {

    /**
     * Compare une date lue à celle du registre.
     *
     * @param current  date lue maintenant
     * @param recorded date de référence (registre, ou autre côté)
     * @return {@code true} si les deux dates sont à considérer comme égales
     */
    boolean sameDate(Instant current, Instant recorded);

    /**
     * Combine deux stratégies pour comparer les dates de deux côtés différents : deux dates sont
     * égales si l'une des stratégies les juge égales, c'est-à-dire à la précision la plus grossière.
     *
     * @param other l'autre stratégie
     * @return la stratégie combinée
     */
    default ChangeDetector or(ChangeDetector other) {
        return (current, recorded) -> sameDate(current, recorded) || other.sameDate(current, recorded);
    }
}
