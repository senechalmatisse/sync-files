package fr.univrouen.filesync.testsupport;

import fr.univrouen.filesync.domain.change.ChangeDetector;
import fr.univrouen.filesync.domain.change.ExactDateDetector;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.TransientStoreException;
import fr.univrouen.filesync.domain.port.ReplicaFactory;
import fr.univrouen.filesync.domain.profile.SideLocation;

import java.net.URI;
import java.nio.file.NoSuchFileException;
import java.util.HashMap;
import java.util.Map;

/**
 * Fabrique de côtés en mémoire, pour les tests des cas d'usage : l'emplacement {@code mem:///A/}
 * désigne le {@link InMemoryFileStore} déclaré sous le nom {@code A}. L'ouverture d'un côté peut
 * échouer pour une raison passagère ({@link #failOpenTransiently}).
 */
public final class InMemoryReplicaFactory implements ReplicaFactory {

    /** Schéma des côtés en mémoire. */
    public static final String SCHEME = "mem";

    private final Map<SideLocation, InMemoryFileStore> stores = new HashMap<>();
    private final Map<SideLocation, Integer> openFailures = new HashMap<>();

    /**
     * @param name nom du côté, par exemple {@code A}
     * @return son emplacement, par exemple {@code mem:///A/}
     */
    public static URI location(String name) {
        return URI.create(SCHEME + ":///" + name + "/");
    }

    /**
     * Déclare un côté, vide au départ, ou rend celui déjà déclaré sous ce nom.
     *
     * @param name nom du côté
     * @return le côté, à remplir et à inspecter
     */
    public InMemoryFileStore side(String name) {
        return stores.computeIfAbsent(SideLocation.of(location(name)), _ -> new InMemoryFileStore());
    }

    /**
     * @param name  nom du côté
     * @param store le côté à servir sous ce nom
     * @return ce côté
     */
    public InMemoryFileStore register(String name, InMemoryFileStore store) {
        stores.put(SideLocation.of(location(name)), store);
        return store;
    }

    /**
     * @param name  nom du côté
     * @param times nombre d'ouvertures qui échoueront pour une raison passagère
     * @return cette fabrique
     */
    public InMemoryReplicaFactory failOpenTransiently(String name, int times) {
        openFailures.put(SideLocation.of(location(name)), times);
        return this;
    }

    @Override
    public boolean supports(SideLocation location) {
        return SCHEME.equals(location.scheme());
    }

    @Override
    public FileStore openStore(SideLocation location) throws NoSuchFileException, TransientStoreException {
        int failures = openFailures.getOrDefault(location, 0);
        if (failures > 0) {
            openFailures.put(location, failures - 1);
            throw new TransientStoreException("Serveur simulé indisponible : " + location);
        }
        InMemoryFileStore store = stores.get(location);
        if (store == null) {
            throw new NoSuchFileException(location.toString(), null, "côté en mémoire non déclaré");
        }
        return store;
    }

    @Override
    public ChangeDetector changeDetector() {
        return ExactDateDetector.INSTANCE;
    }
}
