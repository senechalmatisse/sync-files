package fr.univrouen.filesync.adapters.replica.webdav;

import java.net.PasswordAuthentication;
import java.net.URI;
import java.util.Map;
import java.util.Optional;

/**
 * Source d'identifiants pour un serveur WebDAV. Les identifiants ne sont jamais lus dans
 * {@code p.sync} ni sur la ligne de commande : ils viennent de l'environnement
 * ({@link #fromEnvironment}) ou d'une invite masquée, fournie par le programme.
 */
@FunctionalInterface
public interface CredentialsSource {

    /** Variable d'environnement de l'identifiant. */
    String USER_VARIABLE = "FILESYNC_WEBDAV_USER";

    /** Variable d'environnement du mot de passe. */
    String PASSWORD_VARIABLE = "FILESYNC_WEBDAV_PASSWORD";

    /** Aucun identifiant. */
    CredentialsSource NONE = _ -> Optional.empty();

    /**
     * Fournit les identifiants d'une collection.
     *
     * @param location l'URL de la collection qui demande des identifiants
     * @return les identifiants, ou rien
     */
    Optional<PasswordAuthentication> credentialsFor(URI location);

    /**
     * Lit les identifiants dans l'environnement.
     *
     * @param environment les variables d'environnement
     * @return les identifiants de {@value #USER_VARIABLE} et {@value #PASSWORD_VARIABLE}, pour tout
     *         serveur, si les deux sont définies et l'identifiant non vide
     */
    static CredentialsSource fromEnvironment(Map<String, String> environment) {
        String user = environment.get(USER_VARIABLE);
        String password = environment.get(PASSWORD_VARIABLE);
        if (user == null || user.isBlank() || password == null) {
            return NONE;
        }
        return _ -> Optional.of(new PasswordAuthentication(user, password.toCharArray()));
    }
}
