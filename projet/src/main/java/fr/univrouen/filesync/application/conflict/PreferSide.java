package fr.univrouen.filesync.application.conflict;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.state.Side;

import java.util.Objects;
import java.util.Optional;

/**
 * Garde toujours la version d'un même côté (politiques {@code prefer-a} et {@code prefer-b}).
 *
 * @param side le côté qui l'emporte
 */
public record PreferSide(Side side) implements ConflictResolutionStrategy {

    /** Vérifie le côté. */
    public PreferSide {
        Objects.requireNonNull(side, "side");
    }

    @Override
    public Optional<SyncAction> resolve(Conflict conflict) {
        return conflict.keep(side);
    }
}
