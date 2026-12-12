package fr.univrouen.filesync.domain.port;

import java.io.IOException;
import java.io.Serial;

/**
 * Échec passager d'une opération sur un côté : coupure réseau, délai dépassé, serveur
 * momentanément indisponible (408, 429, 502, 503, 504). Recommencer l'opération un peu plus tard
 * a des chances de réussir ; les autres {@link IOException} sont définitives.
 *
 * <p>Fait partie du contrat de {@link FileStore} : un côté distant la lève, le cœur décide de
 * recommencer ou non, sans connaître le protocole.</p>
 */
public class TransientStoreException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crée l'exception.
     *
     * @param message la cause, lisible par l'utilisateur
     */
    public TransientStoreException(String message) {
        super(message);
    }

    /**
     * Crée l'exception, avec sa cause.
     *
     * @param message la cause, lisible par l'utilisateur
     * @param cause   l'exception d'origine
     */
    public TransientStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
