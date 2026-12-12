package fr.univrouen.filesync.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Le serveur de test range sous un nom sûr ce que les clients lui envoient : il accepte ainsi tout
 * nom, même quand le dossier qu'il sert est sous Windows.
 */
@DisplayName("Serveur WebDAV de test : noms sur le disque")
class WebDavTestServerTest {

    private static final List<String> NAMES = List.of("a b", " espace devant", "<x> \"y\" 'z'.md", "100%.txt",
            "a;b=c#d", "a:b", "q?.txt", "s*|t", "barre\\oblique", "fin.", "fin ", "tab\tici", "été 😀");

    @Test
    @DisplayName("un nom sur le disque ne contient aucun caractère interdit par Windows")
    void diskNamesAreSafeEverywhere() {
        for (String name : NAMES) {
            String disk = WebDavTestServer.diskName(name);
            assertTrue(disk.chars().noneMatch(c -> c < 0x20 || "<>:\"\\|?*".indexOf(c) >= 0), disk);
            assertTrue(!disk.endsWith(".") && !disk.endsWith(" "), disk);
        }
    }

    @Test
    @DisplayName("le nom vu par les clients se retrouve à l'identique")
    void namesSurviveTheRoundTrip() {
        for (String name : NAMES) {
            assertEquals(name, WebDavTestServer.logicalName(WebDavTestServer.diskName(name)));
        }
        assertEquals("notes.txt", WebDavTestServer.diskName("notes.txt"), "un nom ordinaire ne change pas");
    }

    @Test
    @DisplayName("un « % » posé à la main sur le disque reste tel quel")
    void strayPercentIsKept() {
        assertEquals("100%", WebDavTestServer.logicalName("100%"));
        assertEquals("a%zz", WebDavTestServer.logicalName("a%zz"));
    }
}
