package fr.univrouen.filesync.domain.port;

import fr.univrouen.filesync.domain.profile.ProfileName;

import java.io.Serial;

/**
 * Création refusée : un profil porte déjà ce nom, et l'écraser associerait son registre à
 * d'autres dossiers. Comme les autres refus d'une demande, c'est une
 * {@link IllegalArgumentException} : rien n'est écrit.
 */
public final class ProfileAlreadyExistsException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crée l'exception pour un nom déjà pris.
     *
     * @param name le nom déjà pris
     */
    public ProfileAlreadyExistsException(ProfileName name) {
        super("Le profil " + name + " existe déjà");
    }
}
