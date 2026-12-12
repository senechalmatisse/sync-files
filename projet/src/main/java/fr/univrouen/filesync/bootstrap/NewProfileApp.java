package fr.univrouen.filesync.bootstrap;

import fr.univrouen.filesync.adapters.cli.NewProfileController;

import java.util.List;

/**
 * Programme {@code new-profile} : crée un profil et son fichier {@code <nom>.sync}.
 */
public final class NewProfileApp {

    private NewProfileApp() {
    }

    /**
     * Lance le programme {@code new-profile}.
     *
     * @param args les arguments de la ligne de commande
     */
    public static void main(String[] args) {
        int code = CompositionRoot.standard().router().route(NewProfileController.NAME, List.of(args)).code();
        System.out.flush();
        System.err.flush();
        System.exit(code);
    }
}
