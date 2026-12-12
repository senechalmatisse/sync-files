package fr.univrouen.filesync.domain.port;

import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;

import java.io.IOException;
import java.util.Optional;

/**
 * Dépôt des profils : chaque profil, registre compris, est enregistré en entier, de
 * façon atomique, dans un fichier {@code <nom>.sync}.
 */
public interface ProfileRepository {

    /**
     * Indique si un profil existe.
     *
     * @param name un nom de profil
     * @return {@code true} si un profil porte ce nom
     * @throws IOException si le dépôt ne peut pas être lu
     */
    boolean exists(ProfileName name) throws IOException;

    /**
     * Enregistre un nouveau profil.
     *
     * @param profile le profil
     * @throws ProfileAlreadyExistsException si un profil porte déjà ce nom
     * @throws IOException                   si l'écriture échoue
     */
    void create(Profile profile) throws IOException;

    /**
     * Cherche un profil.
     *
     * @param name un nom de profil
     * @return le profil et son registre, vide s'il n'existe pas
     * @throws IOException si le fichier existe mais ne peut pas être lu
     */
    Optional<Profile> find(ProfileName name) throws IOException;

    /**
     * Crée ou remplace un profil, en une seule écriture atomique : on retrouve l'ancienne ou la
     * nouvelle version, jamais un fichier tronqué.
     *
     * @param profile le profil
     * @throws IOException si l'écriture échoue
     */
    void save(Profile profile) throws IOException;
}
