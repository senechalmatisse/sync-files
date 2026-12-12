package fr.univrouen.filesync.adapters.cli;

import java.util.List;

/**
 * Contrôleur d'une sous-commande : lit ses arguments, appelle la façade, confie l'affichage
 * à ses vues et rend le code retour. Il n'écrit lui-même que les erreurs.
 */
@FunctionalInterface
public interface Controller {

    /**
     * Exécute la sous-commande.
     *
     * @param arguments les arguments de la sous-commande, options communes déjà retirées
     * @return le code retour
     */
    ExitCode run(List<String> arguments);
}
