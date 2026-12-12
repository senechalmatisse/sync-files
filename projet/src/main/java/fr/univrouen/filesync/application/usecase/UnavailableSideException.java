package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.Side;

import java.io.Serial;

/**
 * Un côté d'un nouveau profil n'existe pas ou ne peut pas être ouvert : le profil n'est pas créé.
 */
public final class UnavailableSideException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crée l'exception pour un côté inaccessible.
     *
     * @param side     le côté
     * @param location son emplacement
     * @param cause    la raison
     */
    public UnavailableSideException(Side side, SideLocation location, Exception cause) {
        super("Côté " + side + " inaccessible (" + location + ") : " + cause.getMessage(), cause);
    }
}
