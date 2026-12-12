package fr.univrouen.filesync.application;

import fr.univrouen.filesync.application.event.SyncSummary;
import fr.univrouen.filesync.application.usecase.CreateProfile;
import fr.univrouen.filesync.application.usecase.ShowStatus;
import fr.univrouen.filesync.application.usecase.SyncOptions;
import fr.univrouen.filesync.application.usecase.Synchronize;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;

import java.io.IOException;
import java.util.Objects;

/**
 * Façade des trois programmes : un point d'entrée par commande du sujet, qui reçoit les
 * arguments tels que l'utilisateur les a tapés et cache les cas d'usage, le domaine et les ports.
 */
public final class SyncFacade {

    private final CreateProfile createProfile;
    private final Synchronize synchronize;
    private final ShowStatus showStatus;

    /**
     * Crée la façade sur les trois cas d'usage.
     *
     * @param createProfile cas d'usage de {@code new-profile}
     * @param synchronize   cas d'usage de {@code sync}
     * @param showStatus    cas d'usage de {@code syncstat}
     */
    public SyncFacade(CreateProfile createProfile, Synchronize synchronize, ShowStatus showStatus) {
        this.createProfile = Objects.requireNonNull(createProfile, "createProfile");
        this.synchronize = Objects.requireNonNull(synchronize, "synchronize");
        this.showStatus = Objects.requireNonNull(showStatus, "showStatus");
    }

    /**
     * Crée un profil.
     *
     * @param request la demande de création
     * @return le profil enregistré, et s'il en a remplacé un
     * @throws IOException si le profil ne peut pas être enregistré
     * @see CreateProfile#execute
     */
    public CreateProfile.Outcome createProfile(CreateProfile.Request request) throws IOException {
        return createProfile.execute(request);
    }

    /**
     * Synchronise les deux côtés d'un profil.
     *
     * @param profileName le nom du profil, tel que tapé
     * @param options     les options du sync
     * @return le bilan
     * @throws IllegalArgumentException si le nom est invalide ou inconnu
     * @throws IOException              si un côté ou le profil ne peut pas être lu ou écrit
     * @see Synchronize#execute
     */
    public SyncSummary synchronize(String profileName, SyncOptions options) throws IOException {
        return synchronize.execute(new ProfileName(profileName), options);
    }

    /**
     * Lit un profil et son registre.
     *
     * @param profileName le nom du profil, tel que tapé
     * @return le profil et son registre
     * @throws IllegalArgumentException si le nom est invalide ou inconnu
     * @throws IOException              si le fichier du profil ne peut pas être lu
     * @see ShowStatus#execute
     */
    public Profile status(String profileName) throws IOException {
        return showStatus.execute(new ProfileName(profileName));
    }
}
