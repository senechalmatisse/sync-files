package fr.univrouen.filesync.adapters.view;

import fr.univrouen.filesync.domain.profile.Profile;

/**
 * Vue de l'état d'un profil ({@code syncstat}) : une implémentation par format de sortie, choisie
 * par l'option {@code --format} (Strategy).
 */
@FunctionalInterface
public interface StatusView {

    /** Vue muette, pour {@code --quiet} : seul le code retour renseigne (Null Object). */
    StatusView SILENT = _ -> { };

    /**
     * Affiche un profil.
     *
     * @param profile le profil, registre compris
     */
    void render(Profile profile);
}
