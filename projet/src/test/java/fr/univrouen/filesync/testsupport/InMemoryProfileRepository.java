package fr.univrouen.filesync.testsupport;

import fr.univrouen.filesync.domain.port.ProfileAlreadyExistsException;
import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;

import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Double de test du port {@link ProfileRepository} : les profils en mémoire. Il suit le même
 * contrat que le dépôt de fichiers {@code .sync}, vérifié par {@code ProfileRepositoryContractTest}.
 */
public final class InMemoryProfileRepository implements ProfileRepository {

    private final Map<String, Profile> profiles = new TreeMap<>();

    @Override
    public boolean exists(ProfileName name) {
        return profiles.containsKey(name.value());
    }

    @Override
    public void create(Profile profile) {
        if (profiles.putIfAbsent(profile.name().value(), profile) != null) {
            throw new ProfileAlreadyExistsException(profile.name());
        }
    }

    @Override
    public Optional<Profile> find(ProfileName name) {
        return Optional.ofNullable(profiles.get(name.value()));
    }

    @Override
    public void save(Profile profile) {
        profiles.put(profile.name().value(), profile);
    }

    /** @return le nombre de profils enregistrés */
    public int size() {
        return profiles.size();
    }
}
