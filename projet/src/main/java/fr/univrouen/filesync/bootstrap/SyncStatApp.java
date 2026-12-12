package fr.univrouen.filesync.bootstrap;

import fr.univrouen.filesync.adapters.cli.StatusController;

import java.util.List;

/**
 * Programme {@code syncstat} : affiche un profil et son registre.
 */
public final class SyncStatApp {

    private SyncStatApp() {
    }

    /**
     * Lance le programme {@code syncstat}.
     *
     * @param args les arguments de la ligne de commande
     */
    public static void main(String[] args) {
        int code = CompositionRoot.standard().router().route(StatusController.NAME, List.of(args)).code();
        System.out.flush();
        System.err.flush();
        System.exit(code);
    }
}
