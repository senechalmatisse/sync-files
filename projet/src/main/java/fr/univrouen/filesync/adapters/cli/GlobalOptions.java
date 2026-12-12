package fr.univrouen.filesync.adapters.cli;

/**
 * Options communes à toutes les sous-commandes, lues par le routeur. Elles choisissent les vues
 * que la racine de composition branche sur le contrôleur.
 *
 * @param quiet   {@code --quiet} : rien sur la sortie standard, hors questions de conflit ; les
 *                erreurs restent affichées
 * @param verbose {@code --verbose} : détail des opérations, pile d'appels d'une erreur inattendue
 */
public record GlobalOptions(boolean quiet, boolean verbose) {

    /** Sans option commune. */
    public static final GlobalOptions NONE = new GlobalOptions(false, false);

    /** Refuse les deux options à la fois. */
    public GlobalOptions {
        if (quiet && verbose) {
            throw new UsageException("--quiet et --verbose s'excluent");
        }
    }
}
