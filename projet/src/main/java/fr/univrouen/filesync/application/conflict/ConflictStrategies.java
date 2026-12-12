package fr.univrouen.filesync.application.conflict;

import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.state.Side;

import java.util.function.Supplier;

/**
 * Choisit la stratégie qui applique une politique de conflit du profil.
 */
public final class ConflictStrategies {

    private ConflictStrategies() {
    }

    /**
     * Choisit la stratégie qui applique une politique de conflit.
     *
     * @param policy   la politique du profil, ou celle demandée pour ce sync
     * @param ask      la stratégie qui demande à l'utilisateur, pour la politique {@code ask}
     * @param keepBoth fournit la stratégie {@code keep-both} du sync en cours
     * @return la stratégie qui applique la politique
     */
    public static ConflictResolutionStrategy forPolicy(ConflictPolicy policy, ConflictResolutionStrategy ask,
                                                       Supplier<KeepBoth> keepBoth) {
        return switch (policy) {
            case ASK -> ask;
            case NEWEST -> NewestWins.INSTANCE;
            case KEEP_BOTH -> keepBoth.get();
            case PREFER_A -> new PreferSide(Side.A);
            case PREFER_B -> new PreferSide(Side.B);
            case SKIP -> SkipConflicts.INSTANCE;
        };
    }
}
