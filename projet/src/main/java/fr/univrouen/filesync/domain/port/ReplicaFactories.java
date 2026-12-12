package fr.univrouen.filesync.domain.port;

import fr.univrouen.filesync.domain.profile.SideLocation;

import java.util.List;

/**
 * Les fabriques de côtés connues, dans l'ordre où on les interroge : la première qui accepte un
 * emplacement l'ouvre. Ajouter un type de côté, comme le côté WebDAV, revient à ajouter une
 * fabrique ici, depuis la racine de composition, sans toucher au reste.
 */
public final class ReplicaFactories {

    private final List<ReplicaFactory> factories;

    /**
     * Crée le registre des fabriques.
     *
     * @param factories les fabriques, au moins une
     */
    public ReplicaFactories(List<? extends ReplicaFactory> factories) {
        this.factories = List.copyOf(factories);
        if (this.factories.isEmpty()) {
            throw new IllegalArgumentException("Au moins une fabrique de côté est nécessaire");
        }
    }

    /**
     * Crée le registre des fabriques.
     *
     * @param factories les fabriques, au moins une
     * @return ces fabriques, dans cet ordre
     */
    public static ReplicaFactories of(ReplicaFactory... factories) {
        return new ReplicaFactories(List.of(factories));
    }

    /**
     * Choisit la fabrique d'un emplacement.
     *
     * @param location l'emplacement d'un côté
     * @return la première fabrique qui l'accepte
     * @throws IllegalArgumentException si aucune ne l'accepte
     */
    public ReplicaFactory factoryFor(SideLocation location) {
        for (ReplicaFactory factory : factories) {
            if (factory.supports(location)) {
                return factory;
            }
        }
        throw new IllegalArgumentException("Type de côté non pris en charge : « " + location.scheme()
                + ": » dans " + location);
    }
}
