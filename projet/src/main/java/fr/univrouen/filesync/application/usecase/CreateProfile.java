package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.domain.port.ProfileAlreadyExistsException;
import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.InvalidProfileException;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.Side;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Crée un profil (programme {@code new-profile}) : nom valide, deux côtés distincts, non
 * imbriqués et accessibles ; le profil part d'un registre vide. Un profil existant n'est remplacé
 * que sur demande explicite, et repart alors lui aussi d'un registre vide.
 */
public final class CreateProfile {

    private final ProfileRepository profiles;
    private final ReplicaFactories factories;

    /**
     * Crée le cas d'usage.
     *
     * @param profiles  le dépôt des profils
     * @param factories les types de côtés connus
     */
    public CreateProfile(ProfileRepository profiles, ReplicaFactories factories) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.factories = Objects.requireNonNull(factories, "factories");
    }

    /**
     * Demande de création.
     *
     * @param name           nom du profil
     * @param sideA          emplacement du côté A
     * @param sideB          emplacement du côté B
     * @param exclusions     motifs glob à ne pas synchroniser
     * @param conflictPolicy politique de conflit, {@code ask} si absente
     * @param replace        {@code true} pour remplacer un profil existant
     */
    public record Request(String name, URI sideA, URI sideB, List<String> exclusions,
                          Optional<ConflictPolicy> conflictPolicy, boolean replace) {

        /** Fige les exclusions. */
        public Request {
            exclusions = List.copyOf(exclusions);
            Objects.requireNonNull(conflictPolicy, "conflictPolicy");
        }

        /**
         * Crée une demande sans option.
         *
         * @param name  nom du profil
         * @param sideA emplacement du côté A
         * @param sideB emplacement du côté B
         * @return une demande sans option, comme le sujet la décrit
         */
        public static Request of(String name, URI sideA, URI sideB) {
            return new Request(name, sideA, sideB, List.of(), Optional.empty(), false);
        }
    }

    /**
     * Profil enregistré.
     *
     * @param profile  le profil, avec un registre vide
     * @param replaced {@code true} s'il a remplacé un profil du même nom, dont le registre est perdu
     */
    public record Outcome(Profile profile, boolean replaced) {

        /** Vérifie le profil. */
        public Outcome {
            Objects.requireNonNull(profile, "profile");
        }
    }

    /**
     * Crée et enregistre le profil demandé, après avoir vérifié ses deux côtés.
     *
     * @param request la demande
     * @return le profil enregistré, et s'il en a remplacé un
     * @throws InvalidProfileException       si le nom ou les côtés sont invalides : rien n'est écrit
     * @throws UnavailableSideException      si un côté n'existe pas ou ne peut pas être ouvert
     * @throws ProfileAlreadyExistsException si le profil existe et que la demande ne le remplace pas
     * @throws IllegalArgumentException      si un côté est d'un type inconnu
     * @throws IOException                   si le profil ne peut pas être enregistré
     */
    public Outcome execute(Request request) throws IOException {
        Profile.Builder builder = Profile.builder()
                .name(request.name())
                .sideA(request.sideA())
                .sideB(request.sideB())
                .exclusions(request.exclusions());
        request.conflictPolicy().ifPresent(builder::conflictPolicy);
        Profile profile = builder.build();
        for (Side side : Side.values()) {
            requireAvailable(side, profile.side(side));
        }
        if (!request.replace()) {
            profiles.create(profile);
            return new Outcome(profile, false);
        }
        boolean replaced = profiles.exists(profile.name());
        profiles.save(profile);
        return new Outcome(profile, replaced);
    }

    private void requireAvailable(Side side, SideLocation location) {
        try {
            factories.factoryFor(location).openStore(location);
        } catch (IOException e) {
            throw new UnavailableSideException(side, location, e);
        }
    }
}
