package fr.univrouen.filesync.domain.profile;

import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.Side;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Profil de synchronisation : un nom, deux côtés, des réglages et le registre du dernier sync.
 * C'est l'agrégat que {@code p.sync} enregistre en entier.
 *
 * <p>Immuable. Il se construit par {@link #builder()}, qui valide tout dans
 * {@link Builder#build()} : un profil existant est toujours valide.</p>
 */
public final class Profile {

    private final ProfileName name;
    private final SideLocation sideA;
    private final SideLocation sideB;
    private final SyncSettings settings;
    private final Registry registry;

    private Profile(ProfileName name, SideLocation sideA, SideLocation sideB, SyncSettings settings,
                    Registry registry) {
        this.name = name;
        this.sideA = sideA;
        this.sideB = sideB;
        this.settings = settings;
        this.registry = registry;
    }

    /**
     * Rend un constructeur de profil vide.
     *
     * @return un constructeur de profil vide
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Rend un constructeur prérempli avec ce profil.
     *
     * @return un constructeur prérempli avec ce profil, pour en dériver un autre
     */
    public Builder toBuilder() {
        return new Builder()
                .name(name.value())
                .sideA(sideA.uri())
                .sideB(sideB.uri())
                .exclusions(settings.exclusions())
                .conflictPolicy(settings.conflictPolicy())
                .registry(registry);
    }

    /**
     * Rend le nom du profil.
     *
     * @return le nom du profil
     */
    public ProfileName name() {
        return name;
    }

    /**
     * Rend l'emplacement d'un côté.
     *
     * @param side un côté
     * @return l'emplacement de ce côté
     */
    public SideLocation side(Side side) {
        return side == Side.A ? sideA : sideB;
    }

    /**
     * Rend l'emplacement du côté A.
     *
     * @return l'emplacement du côté A
     */
    public SideLocation sideA() {
        return sideA;
    }

    /**
     * Rend l'emplacement du côté B.
     *
     * @return l'emplacement du côté B
     */
    public SideLocation sideB() {
        return sideB;
    }

    /**
     * Rend les réglages.
     *
     * @return les réglages
     */
    public SyncSettings settings() {
        return settings;
    }

    /**
     * Rend le registre du dernier sync.
     *
     * @return le registre du dernier sync
     */
    public Registry registry() {
        return registry;
    }

    /**
     * Rend une copie du profil avec un autre registre.
     *
     * @param newRegistry le registre après un sync
     * @return le même profil avec ce registre
     */
    public Profile withRegistry(Registry newRegistry) {
        return new Profile(name, sideA, sideB, settings, Objects.requireNonNull(newRegistry, "newRegistry"));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Profile profile
                && name.equals(profile.name)
                && sideA.equals(profile.sideA)
                && sideB.equals(profile.sideB)
                && settings.equals(profile.settings)
                && registry.equals(profile.registry);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, sideA, sideB, settings, registry);
    }

    @Override
    public String toString() {
        return "Profile[" + name + " : A=" + sideA + ", B=" + sideB + "]";
    }

    /**
     * Constructeur fluide d'un {@link Profile} (Builder). Les valeurs brutes sont acceptées telles
     * quelles ; {@link #build()} les valide toutes et signale tous les problèmes à la fois.
     */
    public static final class Builder {

        private String name;
        private URI sideA;
        private URI sideB;
        private final List<String> exclusions = new ArrayList<>();
        private ConflictPolicy conflictPolicy = ConflictPolicy.ASK;
        private Registry registry = Registry.empty();

        private Builder() {
        }

        /**
         * Fixe le nom du profil.
         *
         * @param profileName nom du profil
         * @return ce constructeur
         */
        public Builder name(String profileName) {
            this.name = profileName;
            return this;
        }

        /**
         * Fixe l'emplacement du côté A.
         *
         * @param location emplacement du côté A
         * @return ce constructeur
         */
        public Builder sideA(URI location) {
            this.sideA = location;
            return this;
        }

        /**
         * Fixe l'emplacement du côté B.
         *
         * @param location emplacement du côté B
         * @return ce constructeur
         */
        public Builder sideB(URI location) {
            this.sideB = location;
            return this;
        }

        /**
         * Ajoute un motif d'exclusion.
         *
         * @param glob un motif d'exclusion, ajouté aux précédents
         * @return ce constructeur
         */
        public Builder exclude(String glob) {
            exclusions.add(glob);
            return this;
        }

        /**
         * Remplace les motifs d'exclusion.
         *
         * @param globs les motifs d'exclusion, qui remplacent les précédents
         * @return ce constructeur
         */
        public Builder exclusions(Collection<String> globs) {
            exclusions.clear();
            exclusions.addAll(globs);
            return this;
        }

        /**
         * Fixe la politique de conflit.
         *
         * @param policy politique de conflit ; {@link ConflictPolicy#ASK} par défaut
         * @return ce constructeur
         */
        public Builder conflictPolicy(ConflictPolicy policy) {
            this.conflictPolicy = policy;
            return this;
        }

        /**
         * Fixe le registre du profil.
         *
         * @param initialRegistry registre du profil ; vide par défaut
         * @return ce constructeur
         */
        public Builder registry(Registry initialRegistry) {
            this.registry = initialRegistry;
            return this;
        }

        /**
         * Valide le nom, les deux côtés (présents, normalisés, ni égaux ni imbriqués), les motifs
         * d'exclusion et la politique de conflit. L'existence des dossiers demande une entrée-sortie :
         * elle se vérifie hors du domaine, à la création du profil.
         *
         * @return le profil
         * @throws InvalidProfileException avec la liste de tous les problèmes relevés
         */
        public Profile build() {
            List<String> problems = new ArrayList<>();
            ProfileName profileName = validName(problems);
            SideLocation a = validSide(Side.A, sideA, problems);
            SideLocation b = validSide(Side.B, sideB, problems);
            if (a != null && b != null && a.overlaps(b)) {
                problems.add(a.equals(b) ? "A et B désignent le même dossier"
                        : "A et B sont imbriqués : l'un contient l'autre");
            }
            SyncSettings settings = validSettings(problems);
            if (registry == null) {
                problems.add("registre absent");
            }
            if (!problems.isEmpty()) {
                throw new InvalidProfileException(problems);
            }
            return new Profile(profileName, a, b, settings, registry);
        }

        private ProfileName validName(List<String> problems) {
            if (name == null) {
                problems.add("nom du profil absent");
                return null;
            }
            try {
                return new ProfileName(name);
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage());
                return null;
            }
        }

        private static SideLocation validSide(Side side, URI location, List<String> problems) {
            if (location == null) {
                problems.add("côté " + side + " absent");
                return null;
            }
            try {
                return SideLocation.of(location);
            } catch (IllegalArgumentException e) {
                problems.add("côté " + side + " : " + e.getMessage());
                return null;
            }
        }

        private SyncSettings validSettings(List<String> problems) {
            if (conflictPolicy == null) {
                problems.add("politique de conflit absente");
                return null;
            }
            try {
                return new SyncSettings(exclusions, conflictPolicy);
            } catch (IllegalArgumentException e) {
                problems.add(e.getMessage());
                return null;
            }
        }
    }
}
