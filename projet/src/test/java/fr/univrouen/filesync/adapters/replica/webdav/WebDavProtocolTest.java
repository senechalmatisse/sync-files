package fr.univrouen.filesync.adapters.replica.webdav;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.adapters.replica.webdav.MultiStatus.Resource;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Briques du protocole : chemins dans les URL, dates HTTP et réponses {@code 207 Multi-Status}.
 */
@Tag("webdav")
@DisplayName("Protocole WebDAV")
class WebDavProtocolTest {

    private static final Instant RFC_EXAMPLE = Instant.parse("1994-11-06T08:49:37Z");

    @Nested
    @DisplayName("chemins")
    class Paths {

        @Test
        @DisplayName("chaque octet hors des caractères non réservés est encodé, « / » compris")
        void segmentsAreEncoded() {
            assertEquals("a%20b", DavPaths.encodeSegment("a b"));
            assertEquals("%C3%A9t%C3%A9", DavPaths.encodeSegment("été"));
            assertEquals("100%25.txt", DavPaths.encodeSegment("100%.txt"));
            assertEquals("a%3Bb%3Dc%23d%3F", DavPaths.encodeSegment("a;b=c#d?"));
            assertEquals("a%2Fb", DavPaths.encodeSegment("a/b"));
            assertEquals("A-z_0.9~", DavPaths.encodeSegment("A-z_0.9~"));
            assertEquals("%F0%9F%98%80", DavPaths.encodeSegment("😀"));
        }

        @Test
        @DisplayName("un href se lit en URL absolue ou en chemin, encodé ou brut, sans son « / » final")
        void hrefsAreDecoded() {
            assertEquals(List.of("dav", "été & co", "f.txt"),
                    DavPaths.segments("https://h.example.org:8443/dav/%C3%A9t%C3%A9%20&%20co/f.txt"));
            assertEquals(List.of("dav", "été"), DavPaths.segments("/dav/été/"));
            assertEquals(List.of("a+b"), DavPaths.segments("/a+b?x=1#f"));
            assertEquals(List.of(), DavPaths.segments("/"));
            assertEquals(List.of(), DavPaths.segments("http://h"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"relatif/f.txt", "/a//b", "/a/../b", "/a/./b", "/a%2Fb", "/%C3%28", "/%4", "/%zz"})
        @DisplayName("un href relatif, un segment vide, « . », « .. », un « / » encodé ou de l'UTF-8 invalide sont refusés")
        void unsafeHrefsAreRefused(String href) {
            assertThrows(IllegalArgumentException.class, () -> DavPaths.segments(href));
        }

        @Test
        @DisplayName("les URL d'une collection sont construites segment par segment, sans en sortir")
        void collectionBuildsItsUrls() {
            DavCollection collection = DavCollection.of(SideLocation.of(URI.create("https://h.example.org/dav/mes%20notes/")));

            assertEquals(URI.create("https://h.example.org/dav/mes%20notes/"), collection.uri(RelativePath.ROOT, true));
            assertEquals(URI.create("https://h.example.org/dav/mes%20notes/docs/a%20b%3F.txt"),
                    collection.uri(RelativePath.of("docs/a b?.txt"), false));
            assertEquals(URI.create("https://h.example.org/dav/mes%20notes/docs/"),
                    collection.uri(RelativePath.of("docs"), true));
            assertEquals(List.of("dav", "mes notes", "docs"), collection.segmentsOf(RelativePath.of("docs")));
            assertEquals(URI.create("http://127.0.0.1:8080/"),
                    DavCollection.of(SideLocation.of(URI.create("http://127.0.0.1:8080/"))).uri(RelativePath.ROOT, true));
        }
    }

    @Nested
    @DisplayName("dates HTTP")
    class Dates {

        @Test
        @DisplayName("IMF-fixdate, RFC 850 et asctime sont lus, en UTC")
        void threeFormatsAreRead() {
            assertEquals(RFC_EXAMPLE, HttpDates.parse("Sun, 06 Nov 1994 08:49:37 GMT"));
            assertEquals(RFC_EXAMPLE, HttpDates.parse("Sunday, 06-Nov-94 08:49:37 GMT"));
            assertEquals(RFC_EXAMPLE, HttpDates.parse("Sun Nov  6 08:49:37 1994"));
            assertEquals(Instant.parse("2026-12-11T10:00:00Z"), HttpDates.parse(" Fri, 11 Dec 2026 10:00:00 GMT "));
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "2026-12-11T10:00:00Z", "Fri, 11 Dec 2026 25:00:00 GMT", "demain"})
        @DisplayName("tout autre texte est refusé")
        void otherTextsAreRefused(String text) {
            assertThrows(IllegalArgumentException.class, () -> HttpDates.parse(text));
        }
    }

    @Nested
    @DisplayName("réponses 207")
    class MultiStatusResponses {

        @Test
        @DisplayName("propriétés des propstat en 2xx, collections, ETag faibles et préfixes quelconques")
        void propertiesAreRead() throws IOException {
            List<Resource> resources = parse("<?xml version=\"1.0\"?><D:multistatus xmlns:D=\"DAV:\" xmlns:o=\"urn:o\">"
                    + "<D:response><D:href>/dav/</D:href><D:propstat><D:prop><D:resourcetype><D:collection/>"
                    + "</D:resourcetype><D:getlastmodified>Sun, 06 Nov 1994 08:49:37 GMT</D:getlastmodified>"
                    + "</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>"
                    + "<D:response><D:href>/dav/f%20g.txt</D:href>"
                    + "<D:propstat><D:prop><D:resourcetype/><D:getcontentlength> 12 </D:getcontentlength>"
                    + "<D:getlastmodified>Sun, 06 Nov 1994 08:49:37 GMT</D:getlastmodified>"
                    + "<D:getetag>W/\"faible\"</D:getetag><o:collection/>"
                    + "<D:lockdiscovery><D:collection/></D:lockdiscovery></D:prop>"
                    + "<D:status>HTTP/1.1 200 OK</D:status></D:propstat>"
                    + "<D:propstat><D:prop><D:getcontentlength>999</D:getcontentlength></D:prop>"
                    + "<D:status>HTTP/1.1 404 Not Found</D:status></D:propstat></D:response>"
                    + "<D:response><D:href>/dav/absent</D:href><D:status>HTTP/1.1 404 Not Found</D:status></D:response>"
                    + "</D:multistatus>");

            assertEquals(2, resources.size());
            Resource directory = resources.get(0);
            assertTrue(directory.collection());
            assertEquals(-1, directory.size());
            Resource file = resources.get(1);
            assertEquals(List.of("dav", "f g.txt"), file.segments());
            assertFalse(file.collection(), "collection d'un autre espace de noms, ou hors de resourcetype");
            assertEquals(12, file.size(), "seule la propriété du propstat en 200 compte");
            assertEquals(RFC_EXAMPLE, file.lastModified());
            assertEquals("W/\"faible\"", file.etag());
            assertNull(file.strongEtag(), "un ETag faible ne sert pas dans If-Match");
        }

        @Test
        @DisplayName("un document mal formé, un DOCTYPE, un texte démesuré ou une date illisible sont refusés")
        void hostileDocumentsAreRefused() {
            assertThrows(IOException.class, () -> parse("<d:multistatus xmlns:d=\"DAV:\"><d:response>"));
            assertThrows(IOException.class, () -> parse("<!DOCTYPE m [<!ENTITY a \"aaaa\">]><m/>"));
            assertThrows(IOException.class, () -> parse("<d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>/"
                    + "a".repeat(MultiStatus.MAX_TEXT + 1) + "</d:href></d:response></d:multistatus>"));
            assertThrows(IOException.class, () -> parse("<d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>/f"
                    + "</d:href><d:propstat><d:prop><d:getlastmodified>hier</d:getlastmodified></d:prop>"
                    + "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"));
            assertThrows(IOException.class, () -> parse("<d:multistatus xmlns:d=\"DAV:\"><d:response><d:propstat>"
                    + "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"));
        }

        @Test
        @DisplayName("la ligne d'état donne son code, ou -1")
        void statusLinesAreRead() {
            assertEquals(200, MultiStatus.statusCode("HTTP/1.1 200 OK"));
            assertEquals(404, MultiStatus.statusCode(" HTTP/1.1 404 Not Found "));
            assertEquals(207, MultiStatus.statusCode("HTTP/2 207"));
            assertEquals(-1, MultiStatus.statusCode("200 OK"));
        }

        private List<Resource> parse(String xml) throws IOException {
            return MultiStatus.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "test");
        }
    }
}
