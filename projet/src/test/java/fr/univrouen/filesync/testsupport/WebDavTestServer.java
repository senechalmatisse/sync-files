package fr.univrouen.filesync.testsupport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * Serveur WebDAV minimal pour les tests : GET, HEAD, PUT, DELETE, MKCOL et PROPFIND
 * (RFC 4918), construit sur {@code com.sun.net.httpserver} du JDK, sans dépendance.
 *
 * <p>Il sert les fichiers d'un dossier, n'écoute que sur 127.0.0.1 et se comporte comme un vrai
 * serveur sur les points qui comptent pour un client :</p>
 * <ul>
 *   <li>{@code PROPFIND} en {@code Depth: infinity} refusé (403), comme le permet la RFC ;
 *       {@code href} encodés par {@code java.net.URI} (caractères non ASCII laissés bruts) ;</li>
 *   <li>{@code If-Match} et {@code If-None-Match} respectés sur PUT et DELETE (RFC 9110), ETag
 *       pour les fichiers et les collections ;</li>
 *   <li>PUT atomique : le corps est reçu dans un fichier caché, vérifié contre
 *       {@code Content-Length}, puis mis en place ; un envoi interrompu ne laisse rien ;</li>
 *   <li>DELETE d'une collection récursif, comme l'impose la RFC ;</li>
 *   <li>tout nom est accepté, quel que soit le système qui héberge le dossier : sur le disque,
 *       un caractère qu'un système de fichiers peut interdire ({@code < > : " \ | ? *}, un
 *       caractère de contrôle, un point ou une espace final) devient {@code %XX}, comme
 *       {@code %} lui-même ; le client ne voit que les vrais noms ;</li>
 *   <li>une erreur imprévue du serveur répond 500 au lieu de couper la connexion ;</li>
 *   <li>avec {@code honorMtime}, l'en-tête {@code X-OC-MTime} (secondes Unix, extension de
 *       Nextcloud) d'un PUT fixe la date du fichier ; sans, le serveur date lui-même ce qu'il
 *       reçoit.</li>
 * </ul>
 *
 * <p>Pour les tests de robustesse : authentification Basic exigée ({@link #requireBasic}),
 * réponses d'erreur injectées ({@link #failNext}), réponse retardée ({@link #stallNext}) ou coupée
 * au milieu du corps ({@link #stallNextBody}), réponse perdue après l'opération
 * ({@link #dropNextResponse}), redirection des collections demandées sans {@code /} final comme
 * Apache ({@link #redirectCollectionsWithoutSlash}), et journal des requêtes reçues
 * ({@link #requests}).</p>
 *
 * <p>Utilisable dans un test ({@link #start(Path, int, boolean)}) ou seul, pour le script {@code fsynxte01.sh} :
 * {@code java src/test/java/fr/univrouen/filesync/testsupport/WebDavTestServer.java <racine> <port> [--honor-mtime]}</p>
 */
public final class WebDavTestServer implements AutoCloseable {

    /** Date HTTP au format IMF-fixdate : jour sur deux chiffres, toujours en GMT. */
    private static final DateTimeFormatter IMF_FIXDATE =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.ENGLISH);

    /** Caractères écrits {@code %XX} dans un nom sur le disque : interdits par Windows, et l'échappement. */
    private static final String ESCAPED_ON_DISK = "%<>:\"\\|?*";

    /** Préfixe et suffixe des fichiers en cours de réception, jamais listés. */
    private static final String UPLOAD_PREFIX = ".webdav-upload-";
    private static final String UPLOAD_SUFFIX = ".part";

    private final HttpServer server;
    private final ExecutorService executor;
    private final Path root;
    private final boolean honorMtime;
    private final List<Logged> requests = new CopyOnWriteArrayList<>();
    private final AtomicReference<String> expectedAuthorization = new AtomicReference<>();
    private final AtomicInteger failuresLeft = new AtomicInteger();
    private final AtomicInteger failureStatus = new AtomicInteger(503);
    private final AtomicReference<Duration> stall = new AtomicReference<>();
    private final AtomicReference<Duration> bodyStall = new AtomicReference<>();
    private final AtomicBoolean dropResponse = new AtomicBoolean();
    private final AtomicBoolean redirectWithoutSlash = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Requête reçue.
     *
     * @param method  la méthode
     * @param rawPath le chemin, encodé comme reçu
     * @param headers les en-têtes, noms en minuscules
     */
    public record Logged(String method, String rawPath, Map<String, List<String>> headers) {

        /**
         * @param name le nom d'un en-tête, sans souci de casse
         * @return sa première valeur
         */
        public Optional<String> header(String name) {
            List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
            return values == null || values.isEmpty() ? Optional.empty() : Optional.of(values.getFirst());
        }
    }

    private WebDavTestServer(HttpServer server, ExecutorService executor, Path root, boolean honorMtime) {
        this.server = server;
        this.executor = executor;
        this.root = root;
        this.honorMtime = honorMtime;
    }

    /**
     * Démarre un serveur sur 127.0.0.1.
     *
     * @param root       dossier servi (la racine de la collection)
     * @param port       port d'écoute, 0 pour un port libre choisi par le système
     * @param honorMtime {@code true} pour appliquer l'en-tête {@code X-OC-MTime} d'un PUT
     * @return le serveur démarré
     * @throws IOException si le port est indisponible
     */
    public static WebDavTestServer start(Path root, int port, boolean honorMtime) throws IOException {
        Path racine = root.toAbsolutePath().normalize();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        ExecutorService executor = Executors.newCachedThreadPool();
        WebDavTestServer webdav = new WebDavTestServer(server, executor, racine, honorMtime);
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try (exchange) {
                try {
                    webdav.handle(exchange);
                } catch (RuntimeException e) {
                    e.printStackTrace();
                    if (exchange.getResponseCode() == -1) {
                        exchange.sendResponseHeaders(500, -1);   // une réponse franche plutôt qu'une coupure
                    }
                }
            } catch (IOException e) {
                // client parti : rien à répondre
            }
        });
        server.start();
        return webdav;
    }

    /** @return l'URL de la racine, terminée par {@code /} */
    public URI baseUri() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    /** @return le dossier servi */
    public Path root() {
        return root;
    }

    /**
     * Exige une authentification Basic : sans elle, ou avec d'autres identifiants, 401.
     *
     * @param user     l'identifiant attendu
     * @param password le mot de passe attendu
     * @return ce serveur
     */
    public WebDavTestServer requireBasic(String user, String password) {
        String pair = user + ":" + password;
        expectedAuthorization.set("Basic " + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8)));
        return this;
    }

    /**
     * Répond aux {@code count} requêtes suivantes par {@code status}, sans rien faire.
     *
     * @param count  le nombre de requêtes
     * @param status le code de réponse, par exemple 503
     * @return ce serveur
     */
    public WebDavTestServer failNext(int count, int status) {
        failureStatus.set(status);
        failuresLeft.set(count);
        return this;
    }

    /**
     * Attend avant de traiter la requête suivante.
     *
     * @param pause la durée d'attente
     * @return ce serveur
     */
    public WebDavTestServer stallNext(Duration pause) {
        stall.set(pause);
        return this;
    }

    /**
     * Pour le GET suivant : envoie les en-têtes et la moitié du corps, attend, puis envoie le reste.
     *
     * @param pause la durée d'attente
     * @return ce serveur
     */
    public WebDavTestServer stallNextBody(Duration pause) {
        bodyStall.set(pause);
        return this;
    }

    /**
     * Exécute la requête suivante, puis coupe la connexion sans répondre : le client ignore si
     * l'opération a eu lieu.
     *
     * @return ce serveur
     */
    public WebDavTestServer dropNextResponse() {
        dropResponse.set(true);
        return this;
    }

    /**
     * Comme Apache : une collection demandée sans {@code /} final est redirigée (301) vers la même
     * URL avec {@code /}, pour toute méthode.
     *
     * @return ce serveur
     */
    public WebDavTestServer redirectCollectionsWithoutSlash() {
        redirectWithoutSlash.set(true);
        return this;
    }

    /** @return les requêtes reçues, dans l'ordre */
    public List<Logged> requests() {
        return List.copyOf(requests);
    }

    /** Oublie les requêtes reçues. */
    public void clearRequests() {
        requests.clear();
    }

    /** Arrête le serveur ; sans effet s'il l'est déjà. */
    @Override
    public void close() {
        if (closed.getAndSet(true)) {
            return;
        }
        server.stop(0);
        executor.shutdownNow();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Lance un serveur seul, pour un essai à la main ou le script de recette.
     *
     * @param args racine, port, puis {@code --honor-mtime} en option
     * @throws IOException si le serveur ne démarre pas
     */
    static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("Usage : java WebDavTestServer.java <racine> <port> [--honor-mtime]");
            System.exit(1);
        }
        boolean honorMtime = args.length > 2 && "--honor-mtime".equals(args[2]);
        WebDavTestServer server = start(Path.of(args[0]), Integer.parseInt(args[1]), honorMtime);
        System.out.println("WebDAV de test : " + server.baseUri() + " (racine " + server.root() + ")");
    }

    // traitement

    private void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String rawPath = ex.getRequestURI().getRawPath();
        Map<String, List<String>> headers = new TreeMap<>();
        ex.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT), List.copyOf(values)));
        requests.add(new Logged(method, rawPath, headers));

        Duration pause = stall.getAndSet(null);
        if (pause != null) {
            sleep(pause);
        }
        String expected = expectedAuthorization.get();
        if (expected != null && !expected.equals(ex.getRequestHeaders().getFirst("Authorization"))) {
            ex.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"filesync-test\", charset=\"UTF-8\"");
            send(ex, 401, "");
            return;
        }
        if (failuresLeft.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
            send(ex, failureStatus.get(), "");
            return;
        }
        Path target = resolve(rawPath);
        if (target == null) {
            send(ex, 400, "");
            return;
        }
        if (redirectWithoutSlash.get() && Files.isDirectory(target) && !rawPath.endsWith("/")) {
            ex.getResponseHeaders().set("Location", baseUri().resolve(rawPath + "/").toString());
            send(ex, 301, "");
            return;
        }
        boolean read = "GET".equals(method) || "HEAD".equals(method) || "PROPFIND".equals(method);
        if (target.equals(root) && !read) {
            send(ex, 403, "");   // la racine n'est jamais écrite ni supprimée
            return;
        }
        switch (method) {
            case "GET", "HEAD" -> get(ex, target, "HEAD".equals(method));
            case "PUT" -> put(ex, target);
            case "DELETE" -> delete(ex, target);
            case "MKCOL" -> mkcol(ex, target);
            case "PROPFIND" -> propfind(ex, target);
            default -> send(ex, 405, "");
        }
    }

    /** Décode le chemin segment par segment ; {@code null} s'il est illisible ou sort de la racine. */
    private Path resolve(String rawPath) {
        Path target = root;
        for (String segment : rawPath.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            String name = decode(segment);
            if (name == null || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\0")) {
                return null;
            }
            try {
                target = target.resolve(diskName(name));
            } catch (InvalidPathException e) {
                return null;
            }
        }
        return target.normalize().startsWith(root) ? target : null;
    }

    /**
     * Nom sur le disque d'un nom WebDAV : chaque caractère qu'un système de fichiers peut interdire
     * devient {@code %XX}, si bien que le serveur accepte tout nom, même sous Windows.
     *
     * @param name le nom vu par les clients
     * @return le nom du fichier ou du dossier sur le disque
     */
    static String diskName(String name) {
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean last = i == name.length() - 1;
            if (c < 0x20 || ESCAPED_ON_DISK.indexOf(c) >= 0 || (last && (c == '.' || c == ' '))) {
                out.append('%').append(HexFormat.of().withUpperCase().toHexDigits((byte) c));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * Nom vu par les clients d'un fichier ou d'un dossier du disque ; un {@code %} qui n'est pas
     * suivi de deux chiffres hexadécimaux (fichier posé à la main) reste tel quel.
     *
     * @param diskName le nom sur le disque
     * @return le nom WebDAV
     */
    static String logicalName(String diskName) {
        StringBuilder out = new StringBuilder(diskName.length());
        for (int i = 0; i < diskName.length(); i++) {
            char c = diskName.charAt(i);
            if (c == '%' && i + 2 < diskName.length() && isHex(diskName.charAt(i + 1))
                    && isHex(diskName.charAt(i + 2))) {
                out.append((char) HexFormat.fromHexDigits(diskName, i + 1, i + 3));
                i += 2;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static boolean isHex(char c) {
        return Character.digit(c, 16) >= 0;
    }

    private static String decode(String segment) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '%') {
                if (i + 2 >= segment.length()) {
                    return null;
                }
                try {
                    bytes.write(HexFormat.fromHexDigits(segment, i + 1, i + 3));
                } catch (IllegalArgumentException e) {
                    return null;
                }
                i += 2;
            } else {
                bytes.writeBytes(String.valueOf(c).getBytes(StandardCharsets.UTF_8));
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private void get(HttpExchange ex, Path target, boolean head) throws IOException {
        if (!Files.isRegularFile(target)) {
            send(ex, 404, "");
            return;
        }
        byte[] content = Files.readAllBytes(target);
        fileHeaders(ex, target);
        if (head) {
            ex.sendResponseHeaders(200, -1);
            return;
        }
        Duration pause = bodyStall.getAndSet(null);
        ex.sendResponseHeaders(200, content.length == 0 ? -1 : content.length);
        if (content.length == 0) {
            return;
        }
        OutputStream out = ex.getResponseBody();
        if (pause != null) {
            out.write(content, 0, content.length / 2);
            out.flush();
            sleep(pause);
            out.write(content, content.length / 2, content.length - content.length / 2);
        } else {
            out.write(content);
        }
        out.close();
    }

    private void put(HttpExchange ex, Path target) throws IOException {
        if (!Files.isDirectory(target.getParent())) {
            send(ex, 409, "");   // RFC 4918, 9.7.1 : collection parente absente
            return;
        }
        if (Files.isDirectory(target)) {
            send(ex, 405, "");   // une collection ne se remplace pas par PUT
            return;
        }
        if (preconditionFails(ex, target)) {
            send(ex, 412, "");
            return;
        }
        String length = ex.getRequestHeaders().getFirst("Content-Length");
        long expected = length == null ? -1 : Long.parseLong(length.trim());
        boolean existed = Files.exists(target);
        Path upload = target.resolveSibling(UPLOAD_PREFIX + UUID.randomUUID() + UPLOAD_SUFFIX);
        try {
            long received;
            try (InputStream in = ex.getRequestBody()) {
                received = Files.copy(in, upload);
            }
            if (expected >= 0 && received != expected) {
                send(ex, 400, "");   // corps incomplet : rien n'est mis en place
                return;
            }
            String mtime = ex.getRequestHeaders().getFirst("X-OC-MTime");
            if (honorMtime && mtime != null) {
                Files.setLastModifiedTime(upload, FileTime.from(Instant.ofEpochSecond(Long.parseLong(mtime.trim()))));
                ex.getResponseHeaders().set("X-OC-MTime", "accepted");
            }
            Files.move(upload, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(upload);
        }
        fileHeaders(ex, target);
        send(ex, existed ? 204 : 201, "");
    }

    private void delete(HttpExchange ex, Path target) throws IOException {
        if (!Files.exists(target)) {
            send(ex, 404, "");
            return;
        }
        if (preconditionFails(ex, target)) {
            send(ex, 412, "");
            return;
        }
        try (Stream<Path> paths = Files.walk(target)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
        send(ex, 204, "");
    }

    private void mkcol(HttpExchange ex, Path target) throws IOException {
        if (Files.exists(target)) {
            send(ex, 405, "");   // RFC 4918, 9.3.1 : URL déjà utilisée
            return;
        }
        if (!Files.isDirectory(target.getParent())) {
            send(ex, 409, "");   // RFC 4918, 9.3.1 : collections intermédiaires absentes
            return;
        }
        Files.createDirectory(target);
        send(ex, 201, "");
    }

    private void propfind(HttpExchange ex, Path target) throws IOException {
        String depth = Optional.ofNullable(ex.getRequestHeaders().getFirst("Depth")).orElse("infinity");
        if ("infinity".equalsIgnoreCase(depth)) {
            send(ex, 403, "<d:error xmlns:d=\"DAV:\"><d:propfind-finite-depth/></d:error>");
            return;
        }
        if (!Files.exists(target)) {
            send(ex, 404, "");
            return;
        }
        List<Path> nodes = new ArrayList<>(List.of(target));
        if ("1".equals(depth) && Files.isDirectory(target)) {
            try (Stream<Path> children = Files.list(target)) {
                children.filter(child -> !isUpload(child)).sorted().forEach(nodes::add);
            }
        }
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><d:multistatus xmlns:d=\"DAV:\">");
        for (Path node : nodes) {
            xml.append(response(node));
        }
        xml.append("</d:multistatus>");
        ex.getResponseHeaders().set("Content-Type", "application/xml; charset=utf-8");
        send(ex, 207, xml.toString());
    }

    private static boolean isUpload(Path path) {
        String name = path.getFileName().toString();
        return name.startsWith(UPLOAD_PREFIX) && name.endsWith(UPLOAD_SUFFIX);
    }

    private static boolean preconditionFails(HttpExchange ex, Path target) throws IOException {
        String ifMatch = ex.getRequestHeaders().getFirst("If-Match");
        String ifNoneMatch = ex.getRequestHeaders().getFirst("If-None-Match");
        boolean exists = Files.exists(target);
        String current = exists ? etag(target) : null;
        if (ifMatch != null && !(exists && ("*".equals(ifMatch.trim()) || ifMatch.contains(current)))) {
            return true;
        }
        return ifNoneMatch != null && exists && ("*".equals(ifNoneMatch.trim()) || ifNoneMatch.contains(current));
    }

    private String response(Path node) throws IOException {
        boolean dir = Files.isDirectory(node);
        StringBuilder logical = new StringBuilder();
        for (Path part : root.relativize(node)) {
            logical.append('/').append(logicalName(part.toString()));
        }
        String path = logical.isEmpty() ? "/" : logical.toString();
        if (dir && !path.endsWith("/")) {
            path += "/";
        }
        String href;
        try {
            href = new URI(null, null, path, null).getRawPath();
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
        StringBuilder r = new StringBuilder("<d:response><d:href>").append(xml(href))
                .append("</d:href><d:propstat><d:prop>");
        r.append(dir ? "<d:resourcetype><d:collection/></d:resourcetype>" : "<d:resourcetype/>");
        r.append("<d:getlastmodified>").append(httpDate(node)).append("</d:getlastmodified>");
        if (!dir) {
            r.append("<d:getcontentlength>").append(Files.size(node)).append("</d:getcontentlength>");
        }
        r.append("<d:getetag>").append(xml(etag(node))).append("</d:getetag>");
        return r.append("</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>").toString();
    }

    private static String xml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static void fileHeaders(HttpExchange ex, Path file) throws IOException {
        ex.getResponseHeaders().set("Last-Modified", httpDate(file));
        ex.getResponseHeaders().set("ETag", etag(file));
    }

    private static String httpDate(Path p) throws IOException {
        return IMF_FIXDATE.format(Files.getLastModifiedTime(p).toInstant().atOffset(ZoneOffset.UTC));
    }

    /** ETag fort : taille et date d'un fichier ; date et nombre d'enfants d'une collection. */
    private static String etag(Path p) throws IOException {
        if (Files.isDirectory(p)) {
            long children;
            try (Stream<Path> list = Files.list(p)) {
                children = list.filter(child -> !isUpload(child)).count();
            }
            return "\"d-" + Files.getLastModifiedTime(p).to(TimeUnit.NANOSECONDS) + "-" + children + "\"";
        }
        return "\"" + Files.size(p) + "-" + Files.getLastModifiedTime(p).toMillis() + "\"";
    }

    private void send(HttpExchange ex, int status, String body) throws IOException {
        if (dropResponse.getAndSet(false)) {
            return;   // l'échange se ferme sans réponse : la connexion est coupée
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    private static void sleep(Duration pause) {
        try {
            Thread.sleep(pause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
