package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.domain.profile.ProfileName;

import java.io.Serial;

/**
 * Aucun profil ne porte ce nom.
 */
public final class ProfileNotFoundException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crée l'exception pour un profil introuvable.
     *
     * @param name le nom demandé
     */
    public ProfileNotFoundException(ProfileName name) {
        super("Profil inconnu : « " + name + " » ; créez-le d'abord avec new-profile");
    }
}
