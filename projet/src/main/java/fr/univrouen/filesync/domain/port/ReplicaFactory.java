package fr.univrouen.filesync.domain.port;

import fr.univrouen.filesync.domain.change.ChangeDetector;
import fr.univrouen.filesync.domain.profile.SideLocation;

import java.io.IOException;

/**
 * Fabrique d'une famille cohérente d'objets pour un type de côté : l'accès au
 * côté et la façon d'en comparer les dates. Une fabrique par schéma d'URI : {@code file:} pour un
 * dossier local, {@code http(s):} pour WebDAV.
 */
public interface ReplicaFactory {

    /**
     * Indique si cette fabrique ouvre un emplacement.
     *
     * @param location un emplacement
     * @return {@code true} si cette fabrique sait ouvrir cet emplacement
     */
    boolean supports(SideLocation location);

    /**
     * Ouvre le côté d'un emplacement.
     *
     * @param location un emplacement que cette fabrique accepte
     * @return l'accès au côté
     * @throws IOException si le côté n'est pas accessible
     */
    FileStore openStore(SideLocation location) throws IOException;

    /**
     * Rend la comparaison des dates adaptée à ce type de côté.
     *
     * @return la comparaison des dates adaptée à ce type de côté
     */
    ChangeDetector changeDetector();
}
