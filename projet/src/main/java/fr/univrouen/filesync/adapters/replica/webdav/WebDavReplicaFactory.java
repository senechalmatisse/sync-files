package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.domain.change.ChangeDetector;
import fr.univrouen.filesync.domain.change.SecondPrecisionDateDetector;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.ReplicaFactory;
import fr.univrouen.filesync.domain.profile.SideLocation;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

/**
 * Fabrique des côtés WebDAV : une collection désignée par une URI
 * {@code http:} ou {@code https:}, par exemple
 * {@code https://cloud.example.org/remote.php/dav/files/alice/notes/}.
 *
 * <p>Les côtés d'une même fabrique partagent un client HTTP, donc ses connexions et les
 * identifiants obtenus : deux côtés sur le même serveur ne demandent le mot de passe qu'une fois.
 * Les dates d'un serveur WebDAV sont à la seconde ({@code getlastmodified}) : elles sont comparées
 * à la seconde ({@link SecondPrecisionDateDetector}).</p>
 */
public final class WebDavReplicaFactory implements ReplicaFactory {

    private final WebDavClient client;

    /**
     * Délais du client.
     *
     * @param connect délai d'établissement d'une connexion
     * @param idle    délai au-delà duquel un échange sans le moindre octet est abandonné
     */
    public record Timeouts(Duration connect, Duration idle) {

        /** 10 s pour se connecter, 60 s sans octet échangé. */
        public static final Timeouts STANDARD = new Timeouts(Duration.ofSeconds(10), Duration.ofSeconds(60));

        /** Vérifie les composants. */
        public Timeouts {
            Objects.requireNonNull(connect, "connect");
            Objects.requireNonNull(idle, "idle");
            if (connect.isZero() || connect.isNegative() || idle.isZero() || idle.isNegative()) {
                throw new IllegalArgumentException("Délais non positifs : " + connect + ", " + idle);
            }
        }
    }

    /**
     * Crée la fabrique des côtés WebDAV.
     *
     * @param known    identifiants envoyés dès la première requête, par exemple ceux de
     *                 l'environnement ({@link CredentialsSource#fromEnvironment})
     * @param prompt   identifiants demandés après un refus 401, par exemple par une invite masquée
     * @param timeouts délais du client
     */
    public WebDavReplicaFactory(CredentialsSource known, CredentialsSource prompt, Timeouts timeouts) {
        Objects.requireNonNull(timeouts, "timeouts");
        this.client = new WebDavClient(timeouts.connect(), timeouts.idle(), known, prompt);
    }

    @Override
    public boolean supports(SideLocation location) {
        return "http".equals(location.scheme()) || "https".equals(location.scheme());
    }

    /**
     * Ouvre la collection, après avoir vérifié qu'elle existe ({@code PROPFIND Depth: 0}).
     *
     * @throws java.nio.file.NoSuchFileException si la collection est absente du serveur
     * @throws IllegalArgumentException          si l'emplacement n'est pas une URL WebDAV utilisable
     */
    @Override
    public FileStore openStore(SideLocation location) throws IOException {
        WebDavFileStore store = new WebDavFileStore(client, DavCollection.of(location));
        store.checkCollection();
        return store;
    }

    @Override
    public ChangeDetector changeDetector() {
        return SecondPrecisionDateDetector.INSTANCE;
    }
}
