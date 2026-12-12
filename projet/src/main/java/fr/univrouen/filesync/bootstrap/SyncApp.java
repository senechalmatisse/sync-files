package fr.univrouen.filesync.bootstrap;

import fr.univrouen.filesync.adapters.cli.SyncController;

import java.util.List;

/**
 * Programme {@code sync} : synchronise les deux côtés d'un profil.
 */
public final class SyncApp {

    private SyncApp() {
    }

    /**
     * Lance le programme {@code sync}.
     *
     * @param args les arguments de la ligne de commande
     */
    public static void main(String[] args) {
        int code = CompositionRoot.standard().router().route(SyncController.NAME, List.of(args)).code();
        System.out.flush();
        System.err.flush();
        System.exit(code);
    }
}
