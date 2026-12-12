package fr.univrouen.filesync.adapters.storage;

import fr.univrouen.filesync.adapters.xml.SecureXml;
import fr.univrouen.filesync.adapters.xml.SecureXml.Grammar;
import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import org.xml.sax.Attributes;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Format du fichier {@code <nom>.sync} : un profil et son registre, en XML conforme à
 * {@code sync.dtd} (format 2).
 *
 * <p>L'écriture passe par StAX, en un seul passage. La lecture passe par {@link SecureXml} :
 * le {@code DOCTYPE} {@code <!DOCTYPE sync SYSTEM "sync.dtd">} est obligatoire, la DTD est servie
 * depuis le classpath, et tout fichier invalide est refusé avec sa ligne et la cause. Une
 * instance n'a pas d'état et peut servir à plusieurs fils d'exécution.</p>
 */
public final class ProfileXmlMapper {

    /** Version du format, attribut {@code version} de l'élément racine. */
    public static final String FORMAT_VERSION = "2";

    /** Grammaire du format : élément {@code sync}, DTD {@code sync.dtd} lue dans le classpath. */
    public static final Grammar GRAMMAR =
            new Grammar("sync", "sync.dtd", ProfileXmlMapper.class.getResource("sync.dtd"));

    /** Crée un traducteur ; il n'a pas d'état. */
    public ProfileXmlMapper() {
        // rien à préparer
    }

    private static final String INDENT = "  ";

    // écriture

    /**
     * Écrit un profil et son registre en XML.
     *
     * @param profile le profil et son registre
     * @param out     destination, qui n'est pas fermée
     * @throws IOException si l'écriture échoue ou si une valeur ne peut pas s'écrire en XML 1.0
     */
    public void write(Profile profile, OutputStream out) throws IOException {
        try {
            XMLStreamWriter xml = XMLOutputFactory.newDefaultFactory().createXMLStreamWriter(out, "UTF-8");
            xml.writeStartDocument("UTF-8", "1.0");
            newLine(xml, 0);
            xml.writeDTD(GRAMMAR.doctype());
            newLine(xml, 0);
            xml.writeStartElement("sync");
            xml.writeAttribute("version", FORMAT_VERSION);
            writeProfile(xml, profile);
            writeRegistry(xml, profile.registry());
            newLine(xml, 0);
            xml.writeEndElement();
            newLine(xml, 0);
            xml.writeEndDocument();
            xml.close();
        } catch (XMLStreamException e) {
            throw new IOException("Écriture du profil " + profile.name() + " impossible : " + e.getMessage(), e);
        }
    }

    private static void writeProfile(XMLStreamWriter xml, Profile profile) throws XMLStreamException, IOException {
        newLine(xml, 1);
        xml.writeStartElement("profile");
        xml.writeAttribute("on-conflict", profile.settings().conflictPolicy().code());
        element(xml, "name", profile.name().value());
        newLine(xml, 2);
        xml.writeStartElement("side");
        xml.writeAttribute("id", "A");
        xml.writeCharacters(xmlText(profile.sideA().toString(), "côté A"));
        xml.writeEndElement();
        newLine(xml, 2);
        xml.writeStartElement("side");
        xml.writeAttribute("id", "B");
        xml.writeCharacters(xmlText(profile.sideB().toString(), "côté B"));
        xml.writeEndElement();
        for (String glob : profile.settings().exclusions()) {
            element(xml, "exclude", xmlText(glob, "exclusion"));
        }
        newLine(xml, 1);
        xml.writeEndElement();
    }

    private static void writeRegistry(XMLStreamWriter xml, Registry registry) throws XMLStreamException {
        newLine(xml, 1);
        xml.writeStartElement("registry");
        if (registry.lastSync().isPresent()) {
            xml.writeAttribute("last-sync", registry.lastSync().get().toString());
        }
        for (RegistryEntry entry : registry.entries()) {
            newLine(xml, 2);
            xml.writeStartElement("entry");
            if (entry.isDirectory()) {
                xml.writeAttribute("type", "directory");
            } else {
                xml.writeAttribute("date-a", entry.dateA().toString());
                xml.writeAttribute("date-b", entry.dateB().toString());
            }
            // un RelativePath ne contient aucun caractère interdit en XML 1.0
            xml.writeCharacters(entry.path().value());
            xml.writeEndElement();
        }
        if (!registry.isEmpty()) {
            newLine(xml, 1);
        }
        xml.writeEndElement();
    }

    private static void element(XMLStreamWriter xml, String name, String text) throws XMLStreamException {
        newLine(xml, 2);
        xml.writeStartElement(name);
        xml.writeCharacters(text);
        xml.writeEndElement();
    }

    private static void newLine(XMLStreamWriter xml, int depth) throws XMLStreamException {
        xml.writeCharacters("\n" + INDENT.repeat(depth));
    }

    /** Refuse un caractère de contrôle : il serait illégal en XML 1.0, ou modifié à la relecture. */
    private static String xmlText(String text, String what) throws IOException {
        if (!text.equals(RelativePath.printable(text))) {
            throw new IOException(what + " : caractère non enregistrable dans « " + RelativePath.printable(text) + " »");
        }
        return text;
    }

    // lecture

    /**
     * Lit un profil et son registre, validés par {@code sync.dtd}.
     *
     * @param in     le contenu du fichier, lu jusqu'au bout ; l'appelant le ferme
     * @param source le fichier lu, cité dans les messages d'erreur
     * @return le profil et son registre
     * @throws IOException si le fichier est mal formé, invalide selon {@code sync.dtd}, demande une
     *                     ressource externe, ou décrit un profil invalide
     */
    public Profile read(InputStream in, String source) throws IOException {
        SyncDocument document = new SyncDocument();
        try {
            SecureXml.parse(in, source, GRAMMAR, document);
        } catch (SAXParseException e) {
            throw new IOException(source + " : fichier invalide, ligne " + e.getLineNumber() + ", colonne "
                    + e.getColumnNumber() + " : " + e.getMessage(), e);
        } catch (SAXException e) {
            throw new IOException(source + " : fichier invalide : " + e.getMessage(), e);
        }
        return document.profile();
    }

    /** Contenu d'un fichier {@code .sync}, recueilli au fil de la lecture. Une instance par lecture. */
    private static final class SyncDocument extends DefaultHandler {

        private final StringBuilder text = new StringBuilder();
        private final Map<String, String> sides = new HashMap<>();
        private final List<String> exclusions = new ArrayList<>();
        private final List<RegistryEntry> entries = new ArrayList<>();
        private Locator locator;
        private Profile profile;
        private String name;
        private String conflictPolicy;
        private String lastSync;
        private String sideId;
        private String entryType;
        private String dateA;
        private String dateB;

        @Override
        public void setDocumentLocator(Locator documentLocator) {
            this.locator = documentLocator;
        }

        @Override
        public void startElement(String uri, String localName, String element, Attributes attributes) {
            text.setLength(0);
            switch (element) {
                case "profile" -> conflictPolicy = attributes.getValue("on-conflict");
                case "side" -> sideId = attributes.getValue("id");
                case "registry" -> lastSync = attributes.getValue("last-sync");
                case "entry" -> {
                    entryType = attributes.getValue("type");
                    dateA = attributes.getValue("date-a");
                    dateB = attributes.getValue("date-b");
                }
                default -> {
                    // sync, name et exclude n'ont pas d'attribut à lire
                }
            }
        }

        @Override
        public void characters(char[] characters, int start, int length) {
            text.append(characters, start, length);
        }

        @Override
        public void endElement(String uri, String localName, String element) throws SAXException {
            switch (element) {
                case "name" -> name = text.toString().strip();
                case "side" -> {
                    if (sides.put(sideId, text.toString().strip()) != null) {
                        throw error("côté " + sideId + " déclaré deux fois");
                    }
                }
                case "exclude" -> exclusions.add(text.toString());
                case "entry" -> entries.add(entry(text.toString()));
                case "sync" -> profile = build();
                default -> {
                    // profile et registry n'ont pas de texte
                }
            }
        }

        private RegistryEntry entry(String pathText) throws SAXException {
            try {
                RelativePath path = RelativePath.of(pathText);
                if ("directory".equals(entryType)) {
                    if (dateA != null || dateB != null) {
                        throw error("le dossier « " + path + " » ne doit pas avoir de date");
                    }
                    return RegistryEntry.directory(path);
                }
                if (dateA == null || dateB == null) {
                    throw error("le fichier « " + path + " » doit avoir date-a et date-b");
                }
                return RegistryEntry.file(path, instant(dateA, path), instant(dateB, path));
            } catch (IllegalArgumentException e) {
                throw error("entrée « " + RelativePath.printable(pathText) + " » : " + e.getMessage());
            }
        }

        private Instant instant(String value, RelativePath path) throws SAXException {
            try {
                return Instant.parse(value);
            } catch (DateTimeParseException e) {
                throw error("date « " + value + " » de « " + path + " » : ISO 8601 attendue, "
                        + "par exemple 2026-12-01T10:00:00Z");
            }
        }

        private Profile build() throws SAXException {
            try {
                Instant lastSyncInstant = lastSync == null ? null : Instant.parse(lastSync);
                return Profile.builder()
                        .name(name)
                        .sideA(uri("A"))
                        .sideB(uri("B"))
                        .exclusions(exclusions)
                        .conflictPolicy(ConflictPolicy.fromCode(conflictPolicy))
                        .registry(Registry.of(entries, lastSyncInstant))
                        .build();
            } catch (DateTimeParseException e) {
                throw error("date du dernier sync « " + lastSync + " » : ISO 8601 attendue");
            } catch (IllegalArgumentException e) {
                throw error(e.getMessage());
            }
        }

        private URI uri(String side) throws SAXException {
            String value = sides.get(side);
            if (value == null) {
                throw error("côté " + side + " absent");
            }
            try {
                return new URI(value);
            } catch (URISyntaxException e) {
                throw error("côté " + side + " : URI invalide « " + value + " » (" + e.getReason() + ")");
            }
        }

        private SAXParseException error(String message) {
            return new SAXParseException(message, locator);
        }

        Profile profile() throws IOException {
            if (profile == null) {
                throw new IOException("Fichier incomplet : élément sync absent");
            }
            return profile;
        }
    }
}
