package fr.univrouen.filesync.domain.rule;

import java.util.Optional;

/**
 * Maillon de la chaîne de décision : une règle décide si elle sait
 * traiter la situation, sinon elle passe la main à la suivante. Elle ne fait que décider, sans
 * aucun effet de bord.
 */
@FunctionalInterface
public interface SyncRule {

    /**
     * Décide du sort d'un chemin, si la règle s'applique.
     *
     * @param situation l'état figé d'un chemin
     * @return la décision si cette règle s'applique, vide sinon
     */
    Optional<Decision> decide(Situation situation);
}
