package fr.univrouen.filesync.adapters.xml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.adapters.xml.SecureXml.Grammar;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Lecture XML durcie : entités externes, DOCTYPE et sous-ensemble interne, validation.
 */
@DisplayName("XML durci")
class SecureXmlTest {

    private static final String SECRET = "CONTENU-SECRET-LOCAL";
    private static final Grammar GRAMMAR = new Grammar("note", "note.dtd", dtd());

    @TempDir
    Path folder;

    // lecture validante

    @Test
    @DisplayName("un document conforme est lu, avec la valeur par défaut de la DTD")
    void validDocumentIsRead() throws Exception {
        List<String> seen = parse("<!DOCTYPE note SYSTEM \"note.dtd\">\n<note><text>bonjour</text></note>");

        assertEquals(List.of("note lang=fr", "text lang=null", "texte:bonjour"), seen);
    }

    @Test
    @DisplayName("une entité externe vers un fichier local est refusée avant d'être lue (S9)")
    void externalEntityIsRefused() throws Exception {
        Path secret = Files.writeString(folder.resolve("secret.txt"), SECRET);

        SAXException refused = assertThrows(SAXException.class, () -> parse(
                "<!DOCTYPE note [ <!ENTITY xxe SYSTEM \"" + secret.toUri() + "\"> ]>\n<note><text>&xxe;</text></note>"));

        assertFalse(refused.getMessage().contains(SECRET), refused.getMessage());
        assertTrue(refused.getMessage().contains("DOCTYPE"), refused.getMessage());
    }

    @Test
    @DisplayName("même avec le bon DOCTYPE, toute déclaration interne est refusée, entités comprises")
    void internalSubsetIsRefused() {
        String laughs = "<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;\">"
                + "<!ENTITY c \"&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;\">";

        SAXException refused = assertThrows(SAXException.class, () -> parse(
                "<!DOCTYPE note SYSTEM \"note.dtd\" [ " + laughs + " ]>\n<note><text>&c;</text></note>"));

        assertTrue(refused.getMessage().contains("Déclarations dans le DOCTYPE refusées"), refused.getMessage());
    }

    @Test
    @DisplayName("une entité paramètre externe est refusée")
    void externalParameterEntityIsRefused() {
        assertThrows(SAXException.class, () -> parse(
                "<!DOCTYPE note SYSTEM \"note.dtd\" [ <!ENTITY % p SYSTEM \"http://127.0.0.1:9/p.dtd\"> %p; ]>\n"
                        + "<note><text>x</text></note>"));
    }

    @Test
    @DisplayName("un autre DOCTYPE, une autre DTD ou un identifiant public sont refusés")
    void otherDoctypesAreRefused() {
        for (String doctype : List.of("<!DOCTYPE note SYSTEM \"http://127.0.0.1:9/note.dtd\">",
                "<!DOCTYPE note SYSTEM \"../note.dtd\">",
                "<!DOCTYPE autre SYSTEM \"note.dtd\">",
                "<!DOCTYPE note PUBLIC \"-//X//DTD note//FR\" \"note.dtd\">")) {
            SAXException refused = assertThrows(SAXException.class,
                    () -> parse(doctype + "\n<note><text>x</text></note>"), doctype);
            assertTrue(refused.getMessage().contains("DOCTYPE inattendu"), refused.getMessage());
        }
    }

    @Test
    @DisplayName("un document sans DOCTYPE est refusé en le disant")
    void missingDoctypeIsRefused() {
        SAXParseException refused = assertThrows(SAXParseException.class,
                () -> parse("<note><text>x</text></note>"));

        assertTrue(refused.getMessage().contains("DOCTYPE absent"), refused.getMessage());
    }

    @Test
    @DisplayName("un document invalide selon la DTD est refusé, avec sa ligne")
    void invalidDocumentIsRefusedWithLine() {
        SAXParseException refused = assertThrows(SAXParseException.class, () -> parse(
                "<!DOCTYPE note SYSTEM \"note.dtd\">\n<note>\n<inconnu/>\n</note>"));

        assertEquals(4, refused.getLineNumber(), refused.getMessage());
    }

    // outils

    @Test
    @DisplayName("sans grammaire : espaces de noms reconnus, quel que soit le préfixe")
    void namespacedDocumentIsRead() throws Exception {
        List<String> seen = new ArrayList<>();
        SecureXml.parseWithoutDoctype(input("<?xml version=\"1.0\"?><D:a xmlns:D=\"DAV:\"><D:b/><c/></D:a>"),
                "memoire:207", new DefaultHandler() {
                    @Override
                    public void startElement(String uri, String localName, String name, Attributes attributes) {
                        seen.add(uri + "|" + localName);
                    }
                });

        assertEquals(List.of("DAV:|a", "DAV:|b", "|c"), seen);
    }

    @Test
    @DisplayName("sans grammaire : tout DOCTYPE est refusé, ses entités ne sont jamais lues")
    void doctypeIsRefusedWithoutGrammar() throws Exception {
        Path secret = Files.writeString(folder.resolve("secret.txt"), SECRET);
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]><a>&x;</a>";
        List<String> texts = new ArrayList<>();

        SAXParseException error = assertThrows(SAXParseException.class, () -> SecureXml.parseWithoutDoctype(
                input(xml), "memoire:207", new DefaultHandler() {
                    @Override
                    public void characters(char[] characters, int start, int length) {
                        texts.add(new String(characters, start, length));
                    }
                }));

        assertTrue(error.getMessage().contains("DOCTYPE"), error.getMessage());
        assertFalse(String.join("", texts).contains(SECRET));
    }

    @Test
    @DisplayName("sans grammaire : un document mal formé est refusé")
    void malformedDocumentIsRefused() {
        assertThrows(SAXParseException.class, () -> SecureXml.parseWithoutDoctype(input("<a><b></a>"), "memoire:207",
                new DefaultHandler()));
    }

    private static List<String> parse(String body) throws SAXException, IOException {
        List<String> seen = new ArrayList<>();
        DefaultHandler handler = new DefaultHandler() {
            private final StringBuilder text = new StringBuilder();

            @Override
            public void startElement(String uri, String localName, String name, Attributes attributes) {
                seen.add(name + " lang=" + attributes.getValue("lang"));
                text.setLength(0);
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                text.append(ch, start, length);
            }

            @Override
            public void endElement(String uri, String localName, String name) {
                if ("text".equals(name)) {
                    seen.add("texte:" + text);
                }
            }
        };
        SecureXml.parse(input("<?xml version=\"1.0\"?>\n" + body), "memoire:test.xml", GRAMMAR, handler);
        return seen;
    }

    private static InputStream input(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static java.net.URL dtd() {
        try {
            Path file = Files.createTempFile("note", ".dtd");
            file.toFile().deleteOnExit();
            Files.writeString(file, "<!ELEMENT note (text)>\n<!ATTLIST note lang CDATA \"fr\">\n"
                    + "<!ELEMENT text (#PCDATA)>\n<!ATTLIST text lang CDATA #IMPLIED>\n");
            return file.toUri().toURL();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
