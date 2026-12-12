package fr.univrouen.filesync.adapters.cli;

import java.io.Serial;

/**
 * Arguments qui ne respectent pas l'usage d'une sous-commande : l'erreur est suivie de l'usage.
 */
public final class UsageException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crée l'exception.
     *
     * @param message ce qui ne va pas
     */
    public UsageException(String message) {
        super(message);
    }
}
