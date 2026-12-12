package fr.univrouen.filesync.domain.rule;

import fr.univrouen.filesync.domain.action.Conflict;

import java.util.Optional;

/**
 * Premier maillon de la chaîne : un fichier d'un côté face à un dossier de l'autre est un conflit
 * qu'aucune copie ne résout sans perte. Sans état : une seule instance.
 */
public enum TypeMismatchRule implements SyncRule {

    /** L'unique instance. */
    INSTANCE;

    @Override
    public Optional<Decision> decide(Situation situation) {
        return situation.typeMismatch()
                ? Optional.of(Decision.of(Actions.conflict(situation, Conflict.Reason.FILE_AND_DIRECTORY)))
                : Optional.empty();
    }
}
