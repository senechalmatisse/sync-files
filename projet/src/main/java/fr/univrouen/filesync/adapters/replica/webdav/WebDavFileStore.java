package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.adapters.replica.webdav.MultiStatus.Resource;
import fr.univrouen.filesync.adapters.replica.webdav.WebDavClient.Request;
import fr.univrouen.filesync.adapters.replica.webdav.WebDavClient.Response;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.TransientStoreException;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Un côté WebDAV : une collection d'un serveur, lue et écrite par {@code PROPFIND}, {@code GET},
 * {@code PUT}, {@code DELETE} et {@code MKCOL} (RFC 4918).
 *
 * <ul>
 *   <li>Parcours : un {@code PROPFIND Depth: 1} par dossier ; un dossier exclu n'est pas lu.</li>
 *   <li>Écriture : {@code PUT} conditionnel, {@code If-Match} avec l'ETag vu au parcours, ou
 *       {@code If-None-Match: *} pour un fichier nouveau ; un fichier changé sur le serveur depuis
 *       le parcours n'est donc jamais écrasé (412). La date est envoyée dans {@code X-OC-MTime} ;
 *       la date, la taille et l'ETag obtenus sont relus ({@code PROPFIND Depth: 0}).</li>
 *   <li>Suppression : un dossier non vide est refusé avant tout {@code DELETE}, puisqu'en WebDAV
 *       {@code DELETE} supprime une collection avec son contenu ; un fichier est supprimé sous
 *       condition de son ETag, une ressource déjà absente ne change rien.</li>
 *   <li>Création de dossier : {@code MKCOL} ; un dossier déjà là convient, un fichier à sa place
 *       est refusé, un parent absent aussi (409).</li>
 * </ul>
 *
 * <p>Toutes les URL sont construites segment par segment à partir des chemins relatifs : aucune
 * requête ne sort de la collection, et chaque {@code href} reçu doit désigner la ressource
 * interrogée ou l'un de ses enfants directs. Une écriture dont la réponse s'est perdue (échec
 * passager) est reconnue à la tentative suivante : un 412 sur un fichier qui a déjà la taille et la
 * date demandées n'est pas un conflit.</p>
 *
 * <p>Pas sûr entre fils : un côté sert une synchronisation à la fois.</p>
 */
public final class WebDavFileStore implements FileStore {

    private static final byte[] PROPFIND_BODY = ("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/>"
            + "<d:getlastmodified/><d:getetag/></d:prop></d:propfind>").getBytes(StandardCharsets.UTF_8);

    private static final FileContent PROPFIND_CONTENT = new FileContent() {
        @Override
        public InputStream open() {
            return new ByteArrayInputStream(PROPFIND_BODY);
        }

        @Override
        public long size() {
            return PROPFIND_BODY.length;
        }
    };

    private final WebDavClient client;
    private final DavCollection collection;
    /** ETag de chaque fichier connu : vu au dernier parcours ou laissé par la dernière écriture. */
    private final Map<RelativePath, Version> versions = new HashMap<>();
    /** Écritures dont l'issue est inconnue : la réponse n'est pas arrivée. */
    private final Set<RelativePath> uncertainWrites = new HashSet<>();

    WebDavFileStore(WebDavClient client, DavCollection collection) {
        this.client = Objects.requireNonNull(client, "client");
        this.collection = Objects.requireNonNull(collection, "collection");
    }

    /**
     * Vérifie que la collection existe sur le serveur.
     *
     * @throws NoSuchFileException si elle est absente
     * @throws IOException         si ce n'est pas une collection ou que le serveur ne répond pas
     */
    void checkCollection() throws IOException {
        Listing listing = propfind(RelativePath.ROOT, true, 0);
        if (listing == null) {
            throw new NoSuchFileException(collection.display(RelativePath.ROOT), null,
                    "collection introuvable sur le serveur");
        }
        if (!listing.self().collection()) {
            throw new FileSystemException(collection.display(RelativePath.ROOT), null,
                    "n'est pas une collection (dossier) WebDAV");
        }
    }

    // port FileStore

    @Override
    public DirectoryEntry scan(PathSpecification excluded) throws IOException {
        Objects.requireNonNull(excluded, "excluded");
        Map<RelativePath, Version> seen = new HashMap<>();
        DirectoryEntry root = scanDirectory(RelativePath.ROOT, excluded, seen);
        if (root == null) {
            throw new NoSuchFileException(collection.display(RelativePath.ROOT), null,
                    "collection introuvable sur le serveur");
        }
        versions.clear();
        versions.putAll(seen);
        return root;
    }

    @Override
    public InputStream read(RelativePath path) throws IOException {
        requireNotRoot(path);
        Response response = client.send(new Request("GET", collection.uri(path, false), Map.of(), null));
        if (response.status() == 200) {
            return response.body();
        }
        response.close();
        if (response.status() == 404) {
            throw new NoSuchFileException(collection.display(path), null, "fichier absent du serveur");
        }
        throw failure(response);
    }

    @Override
    public Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException {
        requireNotRoot(path);
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(lastModified, "lastModified");
        Version known = versions.get(path);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/octet-stream");
        headers.put("X-OC-MTime", Long.toString(lastModified.getEpochSecond()));
        if (known == null) {
            headers.put("If-None-Match", "*");
        } else if (known.etag() != null) {
            headers.put("If-Match", known.etag());
        }
        Answer answer;
        try {
            answer = call(new Request("PUT", collection.uri(path, false), headers, content));
        } catch (TransientStoreException e) {
            uncertainWrites.add(path);
            throw e;
        }
        Resource written;
        if (answer.success()) {
            written = writtenFile(path, content);
        } else if (answer.status() == 409) {
            throw new NoSuchFileException(collection.display(parent(path)), null, "dossier parent absent du serveur");
        } else if (answer.status() == 412 || answer.status() == 405) {
            written = diagnoseRefusedWrite(path, content, lastModified, known, answer);
        } else {
            throw answer.failure();
        }
        versions.put(path, new Version(written.strongEtag()));
        uncertainWrites.remove(path);
        return written.lastModified();
    }

    @Override
    public void delete(RelativePath path) throws IOException {
        requireNotRoot(path);
        Listing current = propfind(path, false, 1);
        if (current == null) {
            versions.remove(path);
            return;   // déjà absent
        }
        Resource self = current.self();
        String condition;
        URI uri;
        if (self.collection()) {
            if (!current.children().isEmpty()) {
                throw new FileSystemException(collection.display(path), null,
                        "dossier non vide : il n'est pas supprimé");
            }
            condition = self.strongEtag();
            uri = collection.uri(path, true);
        } else {
            Version known = versions.get(path);
            condition = known != null && known.etag() != null ? known.etag() : self.strongEtag();
            uri = collection.uri(path, false);
        }
        Answer answer = call(new Request("DELETE", uri, condition == null ? Map.of() : Map.of("If-Match", condition),
                null));
        if (answer.success() || answer.status() == 404) {
            versions.remove(path);
            return;
        }
        if (answer.status() == 412) {
            throw changedSinceScan(path, "il n'est pas supprimé");
        }
        throw answer.failure();
    }

    @Override
    public void createDirectory(RelativePath path) throws IOException {
        requireNotRoot(path);
        Answer answer = call(new Request("MKCOL", collection.uri(path, true), Map.of(), null));
        if (answer.success()) {
            return;
        }
        if (answer.status() == 409) {
            throw new NoSuchFileException(collection.display(parent(path)), null, "dossier parent absent du serveur");
        }
        if (answer.status() == 405) {
            Listing current = propfind(path, false, 0);
            if (current != null && current.self().collection()) {
                return;   // déjà là
            }
            if (current != null) {
                throw new FileSystemException(collection.display(path), null, "un fichier occupe déjà ce chemin");
            }
        }
        throw answer.failure();
    }

    @Override
    public String toString() {
        return "WebDavFileStore[" + collection.display(RelativePath.ROOT) + "]";
    }

    // parcours

    private DirectoryEntry scanDirectory(RelativePath directory, PathSpecification excluded,
                                         Map<RelativePath, Version> seen) throws IOException {
        Listing listing = propfind(directory, true, 1);
        if (listing == null) {
            return null;   // supprimé pendant le parcours : il est absent
        }
        if (!listing.self().collection()) {
            throw new IOException(collection.display(directory) + " n'est plus une collection : parcours à refaire");
        }
        List<FileNode> children = new ArrayList<>();
        for (Resource child : listing.children()) {
            RelativePath path = childPath(directory, child);
            if (excluded.isSatisfiedBy(path)) {
                continue;
            }
            if (child.collection()) {
                DirectoryEntry subdirectory = scanDirectory(path, excluded, seen);
                if (subdirectory != null) {
                    children.add(subdirectory);
                }
            } else {
                children.add(new FileEntry(path, metadata(child)));
                seen.put(path, new Version(child.strongEtag()));
            }
        }
        try {
            return directory.isRoot() ? DirectoryEntry.root(children) : new DirectoryEntry(directory, children);
        } catch (IllegalArgumentException e) {
            throw new IOException("Réponse PROPFIND incohérente pour " + collection.display(directory) + " : "
                    + e.getMessage(), e);
        }
    }

    private RelativePath childPath(RelativePath directory, Resource child) throws IOException {
        String name = child.segments().getLast();
        try {
            return directory.resolve(name);
        } catch (IllegalArgumentException e) {
            throw new IOException("Fichier non synchronisable dans " + collection.display(directory) + " : "
                    + e.getMessage() + " ; renommez-le pour reprendre la synchronisation", e);
        }
    }

    private FileMetadata metadata(Resource file) throws IOException {
        if (file.lastModified() == null || file.size() < 0) {
            throw new IOException("Réponse PROPFIND incomplète pour « " + RelativePath.printable(file.href())
                    + " » : getlastmodified et getcontentlength sont nécessaires");
        }
        return new FileMetadata(file.lastModified(), file.size());
    }

    // PROPFIND

    /** Ressource interrogée et ses enfants directs. */
    private record Listing(Resource self, List<Resource> children) {
    }

    /**
     * @param path         la ressource
     * @param isCollection {@code true} si c'est une collection connue ; sinon, une redirection vers
     *                     la même URL terminée par {@code /} est suivie, une seule fois
     * @param depth        0 pour la ressource seule, 1 pour ses enfants aussi
     * @return la ressource et ses enfants, ou {@code null} si elle est absente (404)
     */
    private Listing propfind(RelativePath path, boolean isCollection, int depth) throws IOException {
        URI uri = collection.uri(path, isCollection);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Depth", Integer.toString(depth));
        headers.put("Content-Type", "application/xml; charset=utf-8");
        boolean toCollection;
        try (Response response = client.send(new Request("PROPFIND", uri, headers, PROPFIND_CONTENT))) {
            int status = response.status();
            if (status == 404) {
                return null;
            }
            if (status == 207) {
                return listing(path, depth, MultiStatus.parse(response.body(), uri.toString()), uri);
            }
            toCollection = !isCollection && redirectsToCollection(response, uri, path);
            if (!toCollection) {
                throw failure(response);
            }
        }
        return propfind(path, true, depth);
    }

    private boolean redirectsToCollection(Response response, URI uri, RelativePath path) {
        int status = response.status();
        if (status != 301 && status != 302 && status != 307 && status != 308) {
            return false;
        }
        try {
            URI target = uri.resolve(response.header("Location").orElse(""));
            return collection.uri(path, true).getRawPath().equals(target.getRawPath());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private Listing listing(RelativePath path, int depth, List<Resource> resources, URI uri) throws IOException {
        List<String> expected = collection.segmentsOf(path);
        Resource self = null;
        List<Resource> children = new ArrayList<>();
        for (Resource resource : resources) {
            List<String> segments = resource.segments();
            if (segments.equals(expected)) {
                self = self == null ? resource : self;
            } else if (depth == 1 && segments.size() == expected.size() + 1
                    && segments.subList(0, expected.size()).equals(expected)) {
                children.add(resource);
            } else {
                throw new IOException("Réponse PROPFIND de " + uri + " hors de la ressource demandée : « "
                        + RelativePath.printable(resource.href()) + " »");
            }
        }
        if (self == null) {
            throw new IOException("Réponse PROPFIND de " + uri + " sans la ressource demandée");
        }
        return new Listing(self, children);
    }

    // écriture

    /** Relit le fichier écrit : sa date, sa taille, son ETag. */
    private Resource writtenFile(RelativePath path, FileContent content) throws IOException {
        Listing listing = propfind(path, false, 0);
        if (listing == null || listing.self().collection()) {
            throw new IOException(collection.display(path) + " introuvable sur le serveur juste après son écriture");
        }
        Resource written = listing.self();
        if (written.size() != content.size()) {
            throw new IOException(collection.display(path) + " : " + written.size()
                    + " octets sur le serveur au lieu de " + content.size() + " après écriture");
        }
        if (written.lastModified() == null) {
            throw new IOException(collection.display(path) + " : le serveur ne donne pas sa date (getlastmodified)");
        }
        return written;
    }

    /**
     * Écriture refusée (412 ou 405) : un dossier à la place du fichier, un fichier changé depuis le
     * parcours, ou la tentative précédente qui avait abouti.
     */
    private Resource diagnoseRefusedWrite(RelativePath path, FileContent content, Instant lastModified, Version known,
                                          Answer answer) throws IOException {
        Listing listing = propfind(path, false, 0);
        if (listing != null && listing.self().collection()) {
            throw new FileSystemException(collection.display(path), null, "un dossier occupe déjà ce chemin");
        }
        if (answer.status() == 405) {
            throw answer.failure();
        }
        if (listing != null && uncertainWrites.contains(path) && sameAsWritten(listing.self(), content, lastModified)) {
            return listing.self();   // la tentative précédente avait abouti
        }
        if (listing == null) {
            throw new FileSystemException(collection.display(path), null,
                    "supprimé du serveur depuis le parcours : il n'est pas recréé");
        }
        if (known == null) {
            throw new FileSystemException(collection.display(path), null,
                    "un fichier du même nom est apparu sur le serveur depuis le parcours : il n'est pas remplacé");
        }
        throw changedSinceScan(path, "il n'est pas remplacé");
    }

    private static boolean sameAsWritten(Resource found, FileContent content, Instant lastModified) {
        return !found.collection() && found.size() == content.size() && found.lastModified() != null
                && found.lastModified().getEpochSecond() == lastModified.getEpochSecond();
    }

    // outils

    /** ETag fort d'un fichier connu, ou {@code null} si le serveur n'en donne pas d'utilisable. */
    private record Version(String etag) {
    }

    /** Réponse lue puis fermée : son code et sa description. */
    private record Answer(int status, String description) {

        boolean success() {
            return status >= 200 && status < 300;
        }

        IOException failure() {
            return new IOException(description);
        }
    }

    private Answer call(Request request) throws IOException {
        try (Response response = client.send(request)) {
            return new Answer(response.status(), failure(response).getMessage());
        }
    }

    private static IOException failure(Response response) {
        String target = response.header("Location").map(location -> " vers " + RelativePath.printable(location))
                .orElse("");
        return new IOException(response.describe() + target);
    }

    private FileSystemException changedSinceScan(RelativePath path, String consequence) {
        return new FileSystemException(collection.display(path), null,
                "modifié sur le serveur depuis le parcours : " + consequence);
    }

    private static RelativePath parent(RelativePath path) {
        return path.parent().orElse(RelativePath.ROOT);
    }

    private static void requireNotRoot(RelativePath path) {
        if (path.isRoot()) {
            throw new IllegalArgumentException("La racine d'un côté n'est ni lue, ni écrite, ni supprimée");
        }
    }
}
