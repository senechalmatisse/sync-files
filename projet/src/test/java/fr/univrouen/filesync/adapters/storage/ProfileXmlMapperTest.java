package fr.univrouen.filesync.adapters.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Format {@code p.sync} : aller-retour sans perte, texte produit, et refus motivés.
 */
@DisplayName("Format p.sync")
class ProfileXmlMapperTest {

    private static final Instant NANOS = Instant.parse("2026-12-01T10:00:00.123456789Z");
    private static final Instant SECOND = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant LAST_SYNC = Instant.parse("2026-12-09T18:59:47Z");

    private final ProfileXmlMapper mapper = new ProfileXmlMapper();

    @Test
    @DisplayName("un profil complet fait l'aller-retour sans perte")
    void roundTripKeepsEverything() throws IOException {
        Profile profile = Profile.builder()
                .name("photos_2026-ete")
                .sideA(URI.create("file:///home/alice/Photos%20de%20vacances/"))
                .sideB(URI.create("https://dav.example.org/remote.php/dav/files/alice/Photos/"))
                .exclude("*.tmp")
                .exclude("build/**")
                .exclude("a&b<c>\"d\"")
                .conflictPolicy(ConflictPolicy.KEEP_BOTH)
                .registry(Registry.of(List.of(
                        RegistryEntry.directory(RelativePath.of("docs")),
                        RegistryEntry.file(RelativePath.of("docs/notes & <idées> \"v2\".txt"), NANOS, SECOND),
                        RegistryEntry.file(RelativePath.of(" espace devant"), SECOND, SECOND),
                        RegistryEntry.file(RelativePath.of("😀/100%.png"), SECOND, NANOS)), LAST_SYNC))
                .build();

        assertEquals(profile, read(write(profile)));
    }

    @Test
    @DisplayName("un profil neuf, sans registre ni dernier sync, fait l'aller-retour")
    void newProfileRoundTrip() throws IOException {
        Profile profile = Profile.builder().name("p")
                .sideA(URI.create("file:///data/A/")).sideB(URI.create("file:///data/B/")).build();

        String xml = write(profile);

        assertEquals(profile, read(xml));
        assertTrue(xml.contains("<registry></registry>") || xml.contains("<registry/>"), xml);
    }

    @Test
    @DisplayName("le texte produit suit sync.dtd : DOCTYPE, version 2, dates ISO 8601, une ligne par élément")
    void writtenTextFollowsTheFormat() throws IOException {
        Profile profile = Profile.builder().name("p")
                .sideA(URI.create("file:///data/A/")).sideB(URI.create("file:///data/B/"))
                .registry(Registry.of(List.of(RegistryEntry.directory(RelativePath.of("docs")),
                        RegistryEntry.file(RelativePath.of("docs/notes.txt"), SECOND, SECOND)), LAST_SYNC))
                .build();

        List<String> lines = write(profile).lines().toList();

        assertEquals(List.of(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
                "<!DOCTYPE sync SYSTEM \"sync.dtd\">",
                "<sync version=\"2\">",
                "  <profile on-conflict=\"ask\">",
                "    <name>p</name>",
                "    <side id=\"A\">file:///data/A/</side>",
                "    <side id=\"B\">file:///data/B/</side>",
                "  </profile>",
                "  <registry last-sync=\"2026-12-09T18:59:47Z\">",
                "    <entry type=\"directory\">docs</entry>",
                "    <entry date-a=\"2026-12-01T10:00:00Z\" date-b=\"2026-12-01T10:00:00Z\">docs/notes.txt</entry>",
                "  </registry>",
                "</sync>"), lines);
    }

    @Test
    @DisplayName("l'exemple du document de conception se lit, URI sans barre finale comprises")
    void handWrittenExampleIsRead() throws IOException {
        Profile profile = read("""
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE sync SYSTEM "sync.dtd">
                <sync version="2">
                  <profile>
                    <name>p</name>
                    <side id="B">file:///home/alice/B</side>
                    <side id="A">file:///home/alice/A</side>
                  </profile>
                  <registry last-sync="2026-12-09T18:59:47Z">
                    <entry type="directory">docs</entry>
                    <entry date-a="2026-12-01T10:00:00.000Z" date-b="2026-12-01T10:00:00.000Z">docs/notes.txt</entry>
                  </registry>
                </sync>
                """);

        assertEquals("file:///home/alice/A/", profile.sideA().toString());
        assertEquals("file:///home/alice/B/", profile.sideB().toString());
        assertEquals(ConflictPolicy.ASK, profile.settings().conflictPolicy());
        assertEquals(2, profile.registry().size());
        assertEquals(SECOND, profile.registry().entry(RelativePath.of("docs/notes.txt")).orElseThrow().dateA());
        assertEquals(LAST_SYNC, profile.registry().lastSync().orElseThrow());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidFiles")
    @DisplayName("un fichier incohérent est refusé avec la cause")
    void invalidFileIsRefusedWithReason(String reason, String profileXml, String registryXml, String expected) {
        String xml = "<?xml version=\"1.0\"?>\n<!DOCTYPE sync SYSTEM \"sync.dtd\">\n<sync version=\"2\">\n"
                + profileXml + "\n" + registryXml + "\n</sync>\n";

        IOException refused = assertThrows(IOException.class, () -> read(xml));

        assertTrue(refused.getMessage().contains(expected), reason + " : " + refused.getMessage());
        assertTrue(refused.getMessage().startsWith("p.sync : fichier invalide"), refused.getMessage());
    }

    static List<Arguments> invalidFiles() {
        String profile = "<profile><name>p</name><side id=\"A\">file:///data/A/</side><side id=\"B\">file:///data/B/</side></profile>";
        String dated = " date-a=\"2026-01-01T00:00:00Z\" date-b=\"2026-01-01T00:00:00Z\"";
        return List.of(
                Arguments.of("fichier sans date", profile, "<registry><entry>f.txt</entry></registry>", "date-a et date-b"),
                Arguments.of("dossier daté", profile, "<registry><entry type=\"directory\"" + dated + ">d</entry></registry>",
                        "ne doit pas avoir de date"),
                Arguments.of("date illisible", profile,
                        "<registry><entry date-a=\"hier\" date-b=\"2026-01-01T00:00:00Z\">f.txt</entry></registry>", "ISO 8601"),
                Arguments.of("chemin en double", profile,
                        "<registry><entry" + dated + ">f.txt</entry><entry" + dated + ">f.txt</entry></registry>", "double"),
                Arguments.of("chemin qui remonte", profile, "<registry><entry" + dated + ">../f.txt</entry></registry>",
                        "../f.txt"),
                Arguments.of("racine au registre", profile, "<registry><entry type=\"directory\"></entry></registry>",
                        "racine"),
                Arguments.of("côté en double",
                        "<profile><name>p</name><side id=\"A\">file:///data/A/</side><side id=\"A\">file:///data/B/</side></profile>",
                        "<registry/>", "côté A déclaré deux fois"),
                Arguments.of("URI invalide",
                        "<profile><name>p</name><side id=\"A\">file:///data/A b/</side><side id=\"B\">file:///data/B/</side></profile>",
                        "<registry/>", "URI invalide"),
                Arguments.of("A et B imbriqués",
                        "<profile><name>p</name><side id=\"A\">file:///data/</side><side id=\"B\">file:///data/B/</side></profile>",
                        "<registry/>", "imbriqués"),
                Arguments.of("nom invalide",
                        "<profile><name>../evasion</name><side id=\"A\">file:///data/A/</side><side id=\"B\">file:///data/B/</side></profile>",
                        "<registry/>", "Nom de profil invalide"),
                Arguments.of("politique inconnue", profile.replace("<profile>", "<profile on-conflict=\"hasard\">"),
                        "<registry/>", "hasard"),
                Arguments.of("élément inconnu", profile, "<registry><inconnu/></registry>", "ligne 5"));
    }

    @Test
    @DisplayName("une version de format inconnue est refusée")
    void unknownFormatVersionIsRefused() {
        IOException refused = assertThrows(IOException.class, () -> read(
                "<?xml version=\"1.0\"?>\n<!DOCTYPE sync SYSTEM \"sync.dtd\">\n<sync version=\"3\"><profile><name>p</name>"
                        + "<side id=\"A\">file:///a/</side><side id=\"B\">file:///b/</side></profile><registry/></sync>"));

        assertTrue(refused.getMessage().contains("version"), refused.getMessage());
    }

    @Test
    @DisplayName("une exclusion avec caractère de contrôle n'est pas enregistrée en XML corrompu")
    void controlCharacterInExclusionIsNotWritten() {
        Profile profile = Profile.builder().name("p")
                .sideA(URI.create("file:///data/A/")).sideB(URI.create("file:///data/B/"))
                .exclude("a\u0007b").build();

        IOException refused = assertThrows(IOException.class, () -> write(profile));

        assertTrue(refused.getMessage().contains("\\u0007"), refused.getMessage());
        assertFalse(refused.getMessage().contains("\u0007"), "le message ne doit pas contenir le caractère brut");
    }

    // outils

    private String write(Profile profile) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        mapper.write(profile, out);
        return out.toString(StandardCharsets.UTF_8);
    }

    private Profile read(String xml) throws IOException {
        return mapper.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "p.sync");
    }
}
