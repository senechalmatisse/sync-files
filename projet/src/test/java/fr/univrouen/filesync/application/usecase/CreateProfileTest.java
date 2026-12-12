package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.application.SyncFacade;
import fr.univrouen.filesync.domain.port.ProfileAlreadyExistsException;
import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.InvalidProfileException;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.testsupport.InMemoryProfileRepository;
import fr.univrouen.filesync.testsupport.InMemoryReplicaFactory;
import fr.univrouen.filesync.application.store.RetryPolicy;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Créer un profil et consulter son état, par la façade.
 */
@DisplayName("Créer un profil, consulter son état")
class CreateProfileTest {

    private static final URI A = InMemoryReplicaFactory.location("A");
    private static final URI B = InMemoryReplicaFactory.location("B");

    private final InMemoryProfileRepository profiles = new InMemoryProfileRepository();
    private final SyncFacade facade;

    CreateProfileTest() {
        InMemoryReplicaFactory sides = new InMemoryReplicaFactory();
        sides.side("A");
        sides.side("B");
        ReplicaFactories factories = ReplicaFactories.of(sides);
        facade = new SyncFacade(new CreateProfile(profiles, factories),
                new Synchronize(profiles, factories, _ -> Optional.empty(), _ -> { }, Clock.systemUTC(),
                        RetryPolicy.NONE),
                new ShowStatus(profiles));
    }

    @Test
    @DisplayName("le profil est enregistré avec ses exclusions et sa politique, registre vide")
    void createsTheProfile() throws IOException {
        facade.createProfile(new CreateProfile.Request("p", A, B, List.of("*.tmp"),
                Optional.of(ConflictPolicy.NEWEST), false));

        Profile created = facade.status("p");
        assertEquals(ConflictPolicy.NEWEST, created.settings().conflictPolicy());
        assertTrue(created.settings().excluded().isSatisfiedBy(fr.univrouen.filesync.domain.state.RelativePath.of("x.tmp")));
        assertTrue(created.registry().isEmpty());
    }

    @Test
    @DisplayName("un profil existant n'est remplacé que sur demande")
    void existingProfileIsKeptUnlessReplaced() throws IOException {
        assertFalse(facade.createProfile(CreateProfile.Request.of("p", A, B)).replaced());

        assertThrows(ProfileAlreadyExistsException.class,
                () -> facade.createProfile(CreateProfile.Request.of("p", B, A)));
        assertEquals(A, facade.status("p").sideA().uri());

        CreateProfile.Outcome replaced =
                facade.createProfile(new CreateProfile.Request("p", B, A, List.of(), Optional.empty(), true));
        assertTrue(replaced.replaced());
        assertEquals(B, facade.status("p").sideA().uri());
        assertFalse(facade.createProfile(
                new CreateProfile.Request("q", B, A, List.of(), Optional.empty(), true)).replaced(), "--force sur un nom libre : rien n'est remplacé");
    }

    @Test
    @DisplayName("côté introuvable, type de côté inconnu, nom ou côtés invalides : rien n'est enregistré")
    void invalidRequestsSaveNothing() {
        assertThrows(UnavailableSideException.class,
                () -> facade.createProfile(CreateProfile.Request.of("p", A, InMemoryReplicaFactory.location("absent"))));
        assertThrows(IllegalArgumentException.class,
                () -> facade.createProfile(CreateProfile.Request.of("p", A, URI.create("ftp://hote/x/"))));
        assertThrows(InvalidProfileException.class,
                () -> facade.createProfile(CreateProfile.Request.of("../p", A, B)));
        assertThrows(InvalidProfileException.class,
                () -> facade.createProfile(CreateProfile.Request.of("p", A, A)));

        assertEquals(0, profiles.size());
    }

    @Test
    @DisplayName("l'état d'un profil inconnu indique comment le créer")
    void unknownProfile() {
        ProfileNotFoundException missing = assertThrows(ProfileNotFoundException.class, () -> facade.status("p"));

        assertTrue(missing.getMessage().contains("new-profile"), missing.getMessage());
        assertThrows(IllegalArgumentException.class, () -> facade.status("../p"));
        assertEquals(new ProfileName("p"), new ProfileName("p"));
    }
}
