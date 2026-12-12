package fr.univrouen.filesync.bootstrap;

import java.util.List;

/**
 * Programme {@code filesync <sous-commande> [options]} : les trois programmes du sujet sous un
 * seul nom, par exemple {@code filesync sync monProfil}. {@code filesync --help} liste les sous-commandes.
 */
public final class FileSyncApp {

    private FileSyncApp() {
    }

    /**
     * Lance le programme {@code filesync}.
     *
     * @param args les arguments de la ligne de commande
     */
    public static void main(String[] args) {
        int code = CompositionRoot.standard().router().route(List.of(args)).code();
        System.out.flush();
        System.err.flush();
        System.exit(code);
    }
}
