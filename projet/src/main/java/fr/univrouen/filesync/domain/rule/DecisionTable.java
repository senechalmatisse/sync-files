package fr.univrouen.filesync.domain.rule;

import static fr.univrouen.filesync.domain.change.FileStatus.ABSENT;
import static fr.univrouen.filesync.domain.change.FileStatus.CHANGED;
import static fr.univrouen.filesync.domain.change.FileStatus.UNCHANGED;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.change.FileStatus;
import fr.univrouen.filesync.domain.state.Side;

import java.util.Optional;

/**
 * La table de décision, une règle par ligne : chaque constante est un maillon de
 * la chaîne et ne traite que son couple de symboles (A, B).
 *
 * <p>Les neuf couples sont disjoints : l'ordre des règles ne change pas le résultat.
 * Un dossier suit la même table, sur sa seule présence.
 * </p>
 */
public enum DecisionTable implements SyncRule {

    /** Ligne 1, {@code + ⊥} : Af est un nouveau fichier (ou modifié, alors que Bf a été supprimé). */
    NEW_IN_A(1, CHANGED, ABSENT) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(Actions.copy(situation, Side.A));
        }
    },

    /** Ligne 2, {@code ⊥ +} : Bf est un nouveau fichier (ou modifié, alors que Af a été supprimé). */
    NEW_IN_B(2, ABSENT, CHANGED) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(Actions.copy(situation, Side.B));
        }
    },

    /** Ligne 3, {@code = =} : pas de modification. */
    UNCHANGED_ON_BOTH_SIDES(3, UNCHANGED, UNCHANGED) {
        @Override
        Decision act(Situation situation) {
            return Decision.nothing();
        }
    },

    /** Ligne 4, {@code + =} : Af est plus récent. */
    NEWER_IN_A(4, CHANGED, UNCHANGED) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(Actions.copy(situation, Side.A));
        }
    },

    /** Ligne 5, {@code = +} : Bf est plus récent. */
    NEWER_IN_B(5, UNCHANGED, CHANGED) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(Actions.copy(situation, Side.B));
        }
    },

    /** Ligne 6, {@code + +} : dates égales, on enregistre seulement ; sinon c'est un conflit. */
    CHANGED_ON_BOTH_SIDES(6, CHANGED, CHANGED) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(situation.sameDates()
                    ? Actions.record(situation)
                    : Actions.conflict(situation, Conflict.Reason.CHANGED_ON_BOTH_SIDES));
        }
    },

    /** Ligne 7, {@code = ⊥} : Bf a été supprimé ; supprimer Af et retirer l'entrée. */
    DELETED_IN_B(7, UNCHANGED, ABSENT) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(Actions.delete(situation, Side.A));
        }
    },

    /** Ligne 8, {@code ⊥ =} : Af a été supprimé ; supprimer Bf et retirer l'entrée. */
    DELETED_IN_A(8, ABSENT, UNCHANGED) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(Actions.delete(situation, Side.B));
        }
    },

    /** Ligne 9, {@code ⊥ ⊥} : disparu des deux côtés ; retirer l'entrée du registre. */
    GONE_FROM_BOTH_SIDES(9, ABSENT, ABSENT) {
        @Override
        Decision act(Situation situation) {
            return Decision.of(Actions.forget(situation));
        }
    };

    private final int line;
    private final FileStatus statusA;
    private final FileStatus statusB;

    DecisionTable(int line, FileStatus statusA, FileStatus statusB) {
        this.line = line;
        this.statusA = statusA;
        this.statusB = statusB;
    }

    /**
     * Rend le numéro de la ligne dans la table du sujet.
     *
     * @return le numéro de la ligne dans la table
     */
    public int line() {
        return line;
    }

    /**
     * Rend le symbole attendu du côté A.
     *
     * @return le symbole attendu du côté A
     */
    public FileStatus statusA() {
        return statusA;
    }

    /**
     * Rend le symbole attendu du côté B.
     *
     * @return le symbole attendu du côté B
     */
    public FileStatus statusB() {
        return statusB;
    }

    @Override
    public final Optional<Decision> decide(Situation situation) {
        boolean applies = situation.statusA() == statusA && situation.statusB() == statusB;
        return applies ? Optional.of(act(situation)) : Optional.empty();
    }

    /**
     * @param situation une situation dont le couple de symboles est celui de cette ligne
     * @return la décision de cette ligne
     */
    abstract Decision act(Situation situation);
}
