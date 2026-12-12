package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;

import java.io.IOException;
import java.util.Objects;

/**
 * Lit un profil et son registre, pour les afficher (programme {@code syncstat}).
 */
public final class ShowStatus {

    private final ProfileRepository profiles;

    /**
     * Crée le cas d'usage.
     *
     * @param profiles le dépôt des profils
     */
    public ShowStatus(ProfileRepository profiles) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
    }

    /**
     * Lit un profil et son registre.
     *
     * @param name le nom du profil
     * @return le profil, registre compris
     * @throws ProfileNotFoundException si aucun profil ne porte ce nom
     * @throws IOException              si son fichier ne peut pas être lu ou est invalide
     */
    public Profile execute(ProfileName name) throws IOException {
        return profiles.find(name).orElseThrow(() -> new ProfileNotFoundException(name));
    }
}
