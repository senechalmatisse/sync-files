package fr.univrouen.filesync.domain.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;

import java.net.URI;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Nom, emplacements et construction d'un profil.
 */
@DisplayName("Profil")
class ProfileTest {

    private static final URI A = URI.create("file:///home/u/A");
    private static final URI B = URI.create("file:///home/u/B");

    @ParameterizedTest(name = "\"{0}\" est accepté")
    @ValueSource(strings = {"p", "mon-profil_2", "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"})
    @DisplayName("un nom de 1 à 64 caractères sûrs est accepté")
    void validNames(String name) {
        assertEquals(name, new ProfileName(name).value());
    }

    @ParameterizedTest(name = "\"{0}\" est refusé")
    @ValueSource(strings = {"", "../../evasion", "a b", "café", "p.sync", "a/b",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_x"})
    @DisplayName("un nom qui pourrait sortir du dossier d'état est refusé (S8)")
    void invalidNames(String name) {
        assertThrows(IllegalArgumentException.class, () -> new ProfileName(name));
    }

    @Test
    @DisplayName("un emplacement est normalisé : schéma en minuscules, . et .. résolus, / final")
    void locationsAreNormalized() {
        assertEquals(URI.create("file:///home/u/A/"), SideLocation.of(URI.create("FILE:/home/u/x/../A")).uri());
        assertEquals(SideLocation.of(URI.create("file:///home/u/A/")), SideLocation.of(A));
        assertEquals(URI.create("https://serveur.example/dav/A/"),
                SideLocation.of(URI.create("https://serveur.example/dav/A")).uri());
    }

    @ParameterizedTest(name = "{0} est refusé")
    @ValueSource(strings = {"A", "/home/u/A", "https://alice:secret@serveur/dav/", "https://serveur/dav/?x=1",
            "file:///home/u/A#x", "mailto:alice@example.org", "file:/.."})
    @DisplayName("un emplacement relatif, opaque ou porteur d'identifiants est refusé")
    void invalidLocations(String uri) {
        assertThrows(IllegalArgumentException.class, () -> SideLocation.of(URI.create(uri)));
    }

    @Test
    @DisplayName("deux côtés égaux ou imbriqués se chevauchent, deux voisins non")
    void overlappingLocations() {
        SideLocation home = SideLocation.of(URI.create("file:///home/u/"));

        assertTrue(home.overlaps(SideLocation.of(A)));
        assertTrue(SideLocation.of(A).overlaps(home));
        assertTrue(SideLocation.of(A).overlaps(SideLocation.of(URI.create("file:/home/u/A/"))));
        assertFalse(SideLocation.of(A).overlaps(SideLocation.of(URI.create("file:///home/u/AB"))));
        assertFalse(SideLocation.of(A).overlaps(SideLocation.of(B)));
        assertFalse(SideLocation.of(URI.create("https://un/dav/")).overlaps(SideLocation.of(URI.create("https://deux/dav/"))));
    }

    @Test
    @DisplayName("le Builder construit un profil avec des réglages par défaut")
    void builderWithDefaults() {
        Profile profile = Profile.builder().name("p").sideA(A).sideB(B).build();

        assertEquals(new ProfileName("p"), profile.name());
        assertEquals(SideLocation.of(A), profile.side(Side.A));
        assertEquals(SideLocation.of(B), profile.sideB());
        assertEquals(SyncSettings.defaults(), profile.settings());
        assertEquals(Registry.empty(), profile.registry());
    }

    @Test
    @DisplayName("build() relève tous les problèmes à la fois")
    void builderReportsEveryProblem() {
        InvalidProfileException error = assertThrows(InvalidProfileException.class,
                () -> Profile.builder().name("../x").sideA(URI.create("A")).exclude("[").build());

        assertEquals(4, error.problems().size(), error.problems().toString());
        assertTrue(error.problems().contains("côté B absent"), error.problems().toString());
    }

    @Test
    @DisplayName("deux côtés égaux ou imbriqués sont refusés (§1 : deux dossiers distincts)")
    void builderRejectsOverlappingSides() {
        assertThrows(InvalidProfileException.class,
                () -> Profile.builder().name("p").sideA(A).sideB(URI.create("file:///home/u/A/")).build());
        assertThrows(InvalidProfileException.class,
                () -> Profile.builder().name("p").sideA(A).sideB(URI.create("file:///home/u/A/sous")).build());
    }

    @Test
    @DisplayName("réglages, registre et dérivation d'un profil")
    void settingsRegistryAndDerivation() {
        Registry registry = Registry.of(List.of(RegistryEntry.directory(RelativePath.of("docs"))),
                Instant.parse("2026-01-01T10:00:00Z"));
        Profile profile = Profile.builder().name("p").sideA(A).sideB(B)
                .exclude("*.tmp").conflictPolicy(ConflictPolicy.KEEP_BOTH).build();

        Profile synced = profile.withRegistry(registry);

        assertEquals(List.of("*.tmp"), synced.settings().exclusions());
        assertTrue(synced.settings().excluded().isSatisfiedBy(RelativePath.of("docs/x.tmp")));
        assertEquals(registry, synced.registry());
        assertEquals(synced, synced.toBuilder().build());
        assertEquals(ConflictPolicy.KEEP_BOTH, ConflictPolicy.fromCode("keep-both"));
        assertThrows(IllegalArgumentException.class, () -> ConflictPolicy.fromCode("au-hasard"));
    }
}
