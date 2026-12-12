package fr.univrouen.filesync.adapters.view;

import fr.univrouen.filesync.domain.profile.Profile;

/**
 * Vue de la création d'un profil ({@code new-profile}).
 */
@FunctionalInterface
public interface CreationView {

    /** Vue muette, pour {@code --quiet} (Null Object). */
    CreationView SILENT = (profile, replaced) -> { };

    /**
     * Affiche le profil enregistré.
     *
     * @param profile  le profil enregistré
     * @param replaced {@code true} s'il remplace un profil du même nom
     */
    void created(Profile profile, boolean replaced);
}
