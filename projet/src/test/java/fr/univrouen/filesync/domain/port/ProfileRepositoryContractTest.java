package fr.univrouen.filesync.domain.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contrat du port {@link ProfileRepository}, le même pour le dépôt de fichiers {@code .sync} et
 * pour le double en mémoire des tests des cas d'usage.
 */
public abstract class ProfileRepositoryContractTest {

    private static final Instant T1 = Instant.parse("2026-01-02T03:04:05.123456789Z");
    private static final Instant T2 = Instant.parse("2026-02-03T04:05:06Z");

    private ProfileRepository repository;

    /**
     * @return un dépôt vide, neuf pour chaque test
     * @throws IOException si le dépôt ne peut pas être préparé
     */
    protected abstract ProfileRepository newEmptyRepository() throws IOException;

    @BeforeEach
    void openEmptyRepository() throws IOException {
        repository = newEmptyRepository();
    }

    @Test
    @DisplayName("un profil inconnu n'existe pas")
    void unknownProfileIsAbsent() throws IOException {
        assertFalse(repository.exists(new ProfileName("p")));
        assertEquals(Optional.empty(), repository.find(new ProfileName("p")));
    }

    @Test
    @DisplayName("un profil créé se relit à l'identique, registre compris")
    void createdProfileIsFoundUnchanged() throws IOException {
        Profile profile = profile("p", "/data/A/", "/data/B/", registry());

        repository.create(profile);

        assertTrue(repository.exists(new ProfileName("p")));
        assertEquals(Optional.of(profile), repository.find(new ProfileName("p")));
    }

    @Test
    @DisplayName("créer un profil déjà existant est refusé, et l'existant est intact (BUG-04)")
    void createNeverOverwrites() throws IOException {
        Profile original = profile("p", "/data/A1/", "/data/B1/", registry());
        repository.create(original);

        assertThrows(ProfileAlreadyExistsException.class,
                () -> repository.create(profile("p", "/data/A2/", "/data/B2/", Registry.empty())));

        assertEquals(Optional.of(original), repository.find(new ProfileName("p")));
    }

    @Test
    @DisplayName("enregistrer remplace le profil entier : dossiers, réglages et registre")
    void saveReplacesTheWholeProfile() throws IOException {
        repository.create(profile("p", "/data/A/", "/data/B/", registry()));
        Profile replaced = profile("p", "/data/A2/", "/data/B2/", Registry.empty()).toBuilder()
                .exclude("*.tmp")
                .conflictPolicy(ConflictPolicy.PREFER_B)
                .build();

        repository.save(replaced);

        assertEquals(Optional.of(replaced), repository.find(new ProfileName("p")));
    }

    @Test
    @DisplayName("enregistrer un nouveau nom le crée ; les profils restent indépendants")
    void saveCreatesAndProfilesAreIndependent() throws IOException {
        Profile p = profile("p", "/data/A/", "/data/B/", registry());
        Profile q = profile("q", "/data/C/", "/data/D/", Registry.empty());

        repository.save(p);
        repository.save(q);

        assertEquals(Optional.of(p), repository.find(new ProfileName("p")));
        assertEquals(Optional.of(q), repository.find(new ProfileName("q")));
    }

    /** @return un profil vers deux dossiers locaux */
    protected static Profile profile(String name, String pathA, String pathB, Registry registry) {
        return Profile.builder()
                .name(name)
                .sideA(URI.create("file://" + pathA))
                .sideB(URI.create("file://" + pathB))
                .registry(registry)
                .build();
    }

    /** @return un registre avec un dossier, deux fichiers et la date du dernier sync */
    protected static Registry registry() {
        return Registry.of(List.of(
                RegistryEntry.directory(RelativePath.of("docs")),
                RegistryEntry.file(RelativePath.of("docs/notes & idées.txt"), T1, T1),
                RegistryEntry.file(RelativePath.of("photo <1>.jpg"), T1, T2)), T2);
    }
}
