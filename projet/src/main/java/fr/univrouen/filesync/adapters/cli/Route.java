package fr.univrouen.filesync.adapters.cli;

import java.util.Objects;
import java.util.function.Function;

/**
 * Une sous-commande connue du routeur.
 *
 * @param name       son nom, par exemple {@code sync}
 * @param summary    une ligne pour la liste des commandes
 * @param help       son aide complète, affichée par {@code --help}
 * @param controller fabrique de son contrôleur, selon les options communes
 */
public record Route(String name, String summary, String help, Function<GlobalOptions, Controller> controller) {

    /** Vérifie les composants. */
    public Route {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(help, "help");
        Objects.requireNonNull(controller, "controller");
    }
}
