package fr.univrouen.filesync.adapters.xml;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Objects;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.ContentHandler;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DeclHandler;
import org.xml.sax.ext.EntityResolver2;
import org.xml.sax.ext.LexicalHandler;

/**
 * Lecture XML durcie contre les entités externes (XXE) et l'expansion d'entités, partagée par
 * tous les adaptateurs qui lisent du XML.
 *
 * <p>{@link #parse} lit un document qui doit suivre exactement une {@link Grammar} : le
 * {@code DOCTYPE} attendu est obligatoire, la DTD est servie depuis le classpath et le document est
 * validé ; un sous-ensemble interne de DTD est refusé avant que la moindre entité soit lue.
 * {@link #parseWithoutDoctype} lit un document reçu d'un tiers, sans grammaire publiée (réponse
 * {@code 207 Multi-Status} d'un serveur WebDAV) : espaces de noms reconnus, tout {@code DOCTYPE}
 * refusé. Dans les deux cas : traitement sécurisé de JAXP (limites d'expansion), aucun accès réseau
 * ni fichier demandé par le document, aucun message écrit sur la console.</p>
 */
public final class SecureXml {

    private static final String LEXICAL_HANDLER = "http://xml.org/sax/properties/lexical-handler";
    private static final String DECLARATION_HANDLER = "http://xml.org/sax/properties/declaration-handler";

    private SecureXml() {
    }

    /**
     * Grammaire d'un format de fichier : l'élément racine, l'identifiant système que le
     * {@code DOCTYPE} doit citer, et la DTD correspondante, lue depuis le classpath.
     *
     * @param rootElement nom de l'élément racine, par exemple {@code sync}
     * @param systemId    identifiant système exact du {@code DOCTYPE}, par exemple {@code sync.dtd}
     * @param dtd         la DTD, ressource du classpath
     */
    public record Grammar(String rootElement, String systemId, URL dtd) {

        /** Vérifie que les trois éléments sont présents. */
        public Grammar {
            Objects.requireNonNull(rootElement, "rootElement");
            Objects.requireNonNull(systemId, "systemId");
            Objects.requireNonNull(dtd, "dtd : ressource introuvable dans le classpath");
        }

        /**
         * Rend la déclaration {@code DOCTYPE} attendue.
         *
         * @return la déclaration {@code DOCTYPE} attendue en tête du document
         */
        public String doctype() {
            return "<!DOCTYPE " + rootElement + " SYSTEM \"" + systemId + "\">";
        }
    }

    /**
     * Lit et valide un document.
     *
     * @param input    le document, lu jusqu'au bout ; l'appelant le ferme
     * @param systemId identifiant du document dans les messages, par exemple son URI
     * @param grammar  la grammaire que le document doit suivre
     * @param handler  reçoit le contenu du document
     * @throws SAXParseException si le document est mal formé, invalide, ou demande une ressource
     *                           externe : le message cite la ligne et la cause
     * @throws SAXException      si le gestionnaire de contenu refuse le document
     * @throws IOException       si le document ne peut pas être lu
     */
    public static void parse(InputStream input, String systemId, Grammar grammar, ContentHandler handler)
            throws SAXException, IOException {
        XMLReader reader = validatingReader();
        Guard guard = new Guard(grammar);
        reader.setEntityResolver(guard);
        reader.setErrorHandler(guard);
        reader.setProperty(LEXICAL_HANDLER, guard);
        reader.setProperty(DECLARATION_HANDLER, guard);
        reader.setContentHandler(handler);
        InputSource source = new InputSource(input);
        source.setSystemId(systemId);
        reader.parse(source);
    }

    /**
     * Lit un document qui ne doit porter aucun {@code DOCTYPE}, en reconnaissant les espaces de
     * noms : un {@code DOCTYPE}, une entité externe ou un document mal formé arrêtent la lecture.
     *
     * @param input    le document
     * @param systemId son identifiant, pour les messages d'erreur (par exemple l'URL lue)
     * @param handler  reçoit les éléments, avec leur espace de noms
     * @throws SAXException si le document est mal formé ou porte un {@code DOCTYPE}
     * @throws IOException  si la lecture échoue
     */
    public static void parseWithoutDoctype(InputStream input, String systemId, ContentHandler handler)
            throws SAXException, IOException {
        XMLReader reader = namespaceAwareReader();
        reader.setEntityResolver((_, entity) -> {
            throw new SAXException("Ressource externe refusée : " + entity);
        });
        reader.setErrorHandler(FailOnError.INSTANCE);
        reader.setContentHandler(Objects.requireNonNull(handler, "handler"));
        InputSource source = new InputSource(input);
        source.setSystemId(systemId);
        reader.parse(source);
    }

    private static XMLReader namespaceAwareReader() throws SAXException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setValidating(false);
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            SAXParser parser = factory.newSAXParser();
            parser.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            parser.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            return parser.getXMLReader();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("Analyseur XML à espaces de noms impossible à durcir", e);
        }
    }

    /** Toute erreur arrête la lecture ; les avertissements sont ignorés, rien n'est écrit. */
    private enum FailOnError implements ErrorHandler {

        INSTANCE;

        @Override
        public void warning(SAXParseException exception) {
            // un avertissement ne remet pas en cause le document
        }

        @Override
        public void error(SAXParseException exception) throws SAXException {
            throw exception;
        }

        @Override
        public void fatalError(SAXParseException exception) throws SAXException {
            throw exception;
        }
    }

    private static XMLReader validatingReader() throws SAXException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setValidating(true);
            factory.setNamespaceAware(false);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            SAXParser parser = factory.newSAXParser();
            parser.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            parser.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            return parser.getXMLReader();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("Analyseur XML validant impossible à durcir", e);
        }
    }


    /**
     * Garde d'une lecture validante : sert la seule DTD de la grammaire, exige son
     * {@code DOCTYPE}, refuse toute déclaration du sous-ensemble interne (entités comprises) et
     * arrête la lecture à la première erreur. Une instance par lecture.
     */
    private static final class Guard implements EntityResolver2, ErrorHandler, LexicalHandler, DeclHandler {

        private final Grammar grammar;
        private boolean doctypeSeen;
        private boolean inExternalSubset;

        Guard(Grammar grammar) {
            this.grammar = grammar;
        }

        // ressources externes

        @Override
        public InputSource resolveEntity(String name, String publicId, String baseUri, String systemId)
                throws SAXException, IOException {
            boolean externalSubset = name == null || "[dtd]".equals(name);
            if (doctypeSeen && !inExternalSubset && externalSubset && grammar.systemId().equals(systemId)) {
                InputSource dtd = new InputSource(grammar.dtd().openStream());
                dtd.setSystemId(grammar.dtd().toExternalForm());
                return dtd;
            }
            throw new SAXException("Ressource externe refusée : " + systemId);
        }

        @Override
        public InputSource resolveEntity(String publicId, String systemId) throws SAXException, IOException {
            return resolveEntity(null, publicId, null, systemId);
        }

        @Override
        public InputSource getExternalSubset(String name, String baseUri) {
            return null;
        }

        // DOCTYPE et DTD

        @Override
        public void startDTD(String name, String publicId, String systemId) throws SAXException {
            if (!grammar.rootElement().equals(name) || !grammar.systemId().equals(systemId) || publicId != null) {
                throw new SAXException("DOCTYPE inattendu : seul " + grammar.doctype() + " est accepté");
            }
            doctypeSeen = true;
        }

        @Override
        public void startEntity(String name) {
            if ("[dtd]".equals(name)) {
                inExternalSubset = true;
            }
        }

        @Override
        public void endEntity(String name) {
            if ("[dtd]".equals(name)) {
                inExternalSubset = false;
            }
        }

        @Override
        public void elementDecl(String name, String model) throws SAXException {
            requireExternalSubset();
        }

        @Override
        public void attributeDecl(String element, String attribute, String type, String mode, String value)
                throws SAXException {
            requireExternalSubset();
        }

        @Override
        public void internalEntityDecl(String name, String value) throws SAXException {
            requireExternalSubset();
        }

        @Override
        public void externalEntityDecl(String name, String publicId, String systemId) throws SAXException {
            requireExternalSubset();
        }

        private void requireExternalSubset() throws SAXException {
            if (!inExternalSubset) {
                throw new SAXException("Déclarations dans le DOCTYPE refusées : seul " + grammar.doctype()
                        + " est accepté");
            }
        }

        // erreurs

        @Override
        public void warning(SAXParseException exception) {
            // un avertissement n'empêche pas la lecture
        }

        @Override
        public void error(SAXParseException exception) throws SAXException {
            if (!doctypeSeen) {
                throw new SAXParseException("DOCTYPE absent : le document doit commencer par "
                        + grammar.doctype(), exception.getPublicId(), exception.getSystemId(),
                        exception.getLineNumber(), exception.getColumnNumber());
            }
            throw exception;
        }

        @Override
        public void fatalError(SAXParseException exception) throws SAXException {
            throw exception;
        }

        // sans objet

        @Override
        public void endDTD() {
            // rien à vérifier en fin de DOCTYPE
        }

        @Override
        public void startCDATA() {
            // une section CDATA est du texte ordinaire
        }

        @Override
        public void endCDATA() {
            // une section CDATA est du texte ordinaire
        }

        @Override
        public void comment(char[] text, int start, int length) {
            // les commentaires sont ignorés
        }
    }
}
