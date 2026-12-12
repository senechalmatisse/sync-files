package fr.univrouen.filesync.domain.filter;

import fr.univrouen.filesync.domain.state.RelativePath;

/**
 * Critère sur un chemin, combinable avec {@link #and}, {@link #or} et
 * {@link #not}. Sert à décrire les chemins exclus de la synchronisation.
 */
@FunctionalInterface
public interface PathSpecification {

    /**
     * Indique si un chemin satisfait le critère.
     *
     * @param path un chemin
     * @return {@code true} si le chemin satisfait le critère
     */
    boolean isSatisfiedBy(RelativePath path);

    /**
     * Combine ce critère et un autre : les deux doivent être satisfaits.
     *
     * @param other un autre critère
     * @return le critère satisfait quand les deux le sont
     */
    default PathSpecification and(PathSpecification other) {
        return path -> isSatisfiedBy(path) && other.isSatisfiedBy(path);
    }

    /**
     * Combine ce critère et un autre : l'un des deux suffit.
     *
     * @param other un autre critère
     * @return le critère satisfait quand l'un des deux l'est
     */
    default PathSpecification or(PathSpecification other) {
        return path -> isSatisfiedBy(path) || other.isSatisfiedBy(path);
    }

    /**
     * Rend le critère contraire.
     *
     * @return le critère contraire
     */
    default PathSpecification not() {
        return path -> !isSatisfiedBy(path);
    }

    /**
     * Rend le critère qu'aucun chemin ne satisfait.
     *
     * @return le critère qu'aucun chemin ne satisfait : rien n'est exclu
     */
    static PathSpecification none() {
        return path -> false;
    }
}
