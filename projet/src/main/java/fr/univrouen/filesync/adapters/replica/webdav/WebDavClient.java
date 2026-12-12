package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.TransientStoreException;
import org.jetbrains.annotations.NotNull;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.PasswordAuthentication;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import javax.net.ssl.SSLException;

/**
 * Échanges HTTP avec un serveur WebDAV, partagés par les côtés d'une même fabrique : un client
 * du JDK, l'authentification, la surveillance des délais et la traduction des erreurs réseau.
 *
 * <p>Authentification Basic (RFC 7617, en UTF-8) : les identifiants de l'environnement sont
 * envoyés dès la première requête ; sans eux, l'invite n'est consultée qu'après un refus 401, une
 * seule fois par serveur. Ils ne partent jamais en {@code http://} vers une autre machine que la
 * machine locale. Un refus 401 avec des identifiants est définitif : aucune nouvelle invite.</p>
 *
 * <p>Erreurs : délai dépassé, connexion impossible ou coupée, et réponses 408, 429, 502, 503 et
 * 504 deviennent des {@link TransientStoreException} ; une erreur TLS (certificat refusé) est
 * définitive.</p>
 */
final class WebDavClient {

    /** Réponses qui annoncent un échec passager. */
    private static final Set<Integer> TRANSIENT_STATUSES = Set.of(408, 429, 502, 503, 504);

    private static final Pattern LOOPBACK_IPV4 = Pattern.compile("^127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$");

    private final HttpClient http;
    private final IdleWatchdog watchdog;
    private final Duration connectTimeout;
    private final CredentialsSource known;
    private final CredentialsSource prompt;
    private final Map<String, String> authorizations = new ConcurrentHashMap<>();

    /**
     * @param connectTimeout le délai d'établissement d'une connexion
     * @param idleTimeout    le délai au-delà duquel un échange sans progrès est abandonné
     * @param known          les identifiants envoyés d'emblée (environnement)
     * @param prompt         les identifiants demandés après un refus 401 (invite)
     */
    WebDavClient(Duration connectTimeout, Duration idleTimeout, CredentialsSource known, CredentialsSource prompt) {
        this.connectTimeout = Objects.requireNonNull(connectTimeout, "connectTimeout");
        this.watchdog = new IdleWatchdog(idleTimeout);
        this.known = Objects.requireNonNull(known, "known");
        this.prompt = Objects.requireNonNull(prompt, "prompt");
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * Requête WebDAV.
     *
     * @param method  la méthode, par exemple {@code PROPFIND}
     * @param uri     l'URL
     * @param headers les en-têtes, dans l'ordre
     * @param body    le corps, ou {@code null} pour aucun ; rouvert si la requête doit être renvoyée
     */
    record Request(String method, URI uri, Map<String, String> headers, FileContent body) {

        /** Fige les en-têtes. */
        Request {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(uri, "uri");
            headers = new LinkedHashMap<>(headers);
        }

        /** @return la requête, pour un message : méthode et URL */
        String describe() {
            return method + " " + uri;
        }
    }

    /** Réponse : son code, ses en-têtes et son corps, à fermer. */
    static final class Response implements AutoCloseable {

        /** Octets lus au plus pour vider un corps avant de le fermer. */
        static final int DRAIN_LIMIT = 65_536;

        private final Request request;
        private final int status;
        private final HttpHeaders headers;
        private final InputStream body;

        private Response(Request request, int status, HttpHeaders headers, InputStream body) {
            this.request = request;
            this.status = status;
            this.headers = headers;
            this.body = body;
        }

        /** @return le code de la réponse */
        int status() {
            return status;
        }

        /**
         * @param name le nom d'un en-tête
         * @return sa première valeur
         */
        Optional<String> header(String name) {
            return headers.firstValue(name);
        }

        /** @return le corps, surveillé : sans octet pendant le délai d'inactivité, la lecture échoue */
        InputStream body() {
            return body;
        }

        /** @return la requête et ce code, pour un message d'erreur */
        String describe() {
            return request.describe() + " : " + status + " (" + reason(status) + ")";
        }

        /**
         * Lit ce qui reste d'un corps court, pour que la connexion serve à la requête suivante,
         * puis le ferme ; au-delà de {@value #DRAIN_LIMIT} octets, le corps est abandonné.
         */
        @Override
        public void close() {
            try (InputStream rest = body) {
                byte[] buffer = new byte[8192];
                long left = DRAIN_LIMIT;
                int read = 0;
                while (left > 0 && read >= 0) {
                    read = rest.read(buffer, 0, (int) Math.min(buffer.length, left));
                    left -= Math.max(read, 0);
                }
            } catch (IOException e) {
                // corps abandonné : rien à récupérer
            }
        }
    }

    /**
     * Envoie une requête, en s'authentifiant si besoin.
     *
     * @param request la requête
     * @return la réponse, à fermer ; jamais un refus 401
     * @throws TransientStoreException si l'échec est passager
     * @throws IOException             si l'échange échoue ou que l'authentification est refusée
     */
    Response send(Request request) throws IOException {
        String origin = origin(request.uri());
        URI originUri = URI.create(origin + "/");
        String authorization = authorizations.get(origin);
        if (authorization == null && mayAuthenticate(request.uri())) {
            Optional<PasswordAuthentication> credentials = known.credentialsFor(originUri);
            if (credentials.isPresent()) {
                authorization = basic(credentials.get());
                authorizations.put(origin, authorization);
            }
        }
        Response response = exchange(request, authorization);
        if (response.status() != 401) {
            return response;
        }
        String challenge = response.header("WWW-Authenticate").orElse("");
        response.close();
        if (authorization != null) {
            throw new IOException(request.describe() + " : identifiants refusés par " + origin + " (401)");
        }
        if (!challenge.isEmpty() && !challenge.toLowerCase(Locale.ROOT).contains("basic")) {
            throw new IOException(request.describe() + " : " + origin + " demande une authentification autre que "
                    + "Basic, non prise en charge");
        }
        if (!mayAuthenticate(request.uri())) {
            throw new IOException(request.describe() + " : " + origin + " demande une authentification ; les "
                    + "identifiants ne sont jamais envoyés en http:// hors de la machine locale, utilisez https://");
        }
        Optional<PasswordAuthentication> credentials = known.credentialsFor(originUri)
                .or(() -> prompt.credentialsFor(originUri));
        if (credentials.isEmpty()) {
            throw new IOException(request.describe() + " : " + origin + " demande une authentification (401) ; "
                    + "définissez " + CredentialsSource.USER_VARIABLE + " et " + CredentialsSource.PASSWORD_VARIABLE);
        }
        authorization = basic(credentials.get());
        authorizations.put(origin, authorization);
        response = exchange(request, authorization);
        if (response.status() == 401) {
            response.close();
            throw new IOException(request.describe() + " : identifiants refusés par " + origin + " (401)");
        }
        return response;
    }

    /**
     * @param uri une URL
     * @return {@code true} si des identifiants peuvent l'accompagner : en {@code https://}, ou en
     *         {@code http://} vers la machine locale
     */
    static boolean mayAuthenticate(URI uri) {
        if ("https".equalsIgnoreCase(uri.getScheme())) {
            return true;
        }
        String host = uri.getHost();
        return host != null && (host.equalsIgnoreCase("localhost") || LOOPBACK_IPV4.matcher(host).matches()
                || host.equals("[::1]"));
    }

    /**
     * @param status un code de réponse HTTP
     * @return sa signification, pour un message
     */
    static String reason(int status) {
        return switch (status) {
            case 301, 302, 303, 307, 308 -> "redirection non suivie";
            case 400 -> "requête refusée";
            case 401 -> "authentification requise";
            case 403 -> "accès interdit";
            case 404 -> "introuvable";
            case 405 -> "méthode refusée à cet emplacement";
            case 408 -> "délai dépassé côté serveur";
            case 409 -> "conflit : dossier parent absent";
            case 412 -> "condition non remplie : modifié entre-temps";
            case 413 -> "fichier trop gros pour le serveur";
            case 415 -> "type de contenu refusé";
            case 423 -> "verrouillé";
            case 429 -> "trop de requêtes";
            case 500 -> "erreur interne du serveur";
            case 502 -> "passerelle en erreur";
            case 503 -> "service indisponible";
            case 504 -> "passerelle sans réponse";
            case 507 -> "espace insuffisant sur le serveur";
            default -> status >= 500 ? "erreur du serveur" : status >= 400 ? "refusé" : "réponse inattendue";
        };
    }

    private static String origin(URI uri) {
        return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority();
    }

    private static String basic(PasswordAuthentication credentials) {
        char[] password = credentials.getPassword();
        try {
            String pair = credentials.getUserName() + ":" + new String(password);
            return "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8));
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    // un échange

    private Response exchange(Request request, String authorization) throws IOException {
        IdleWatchdog.Activity activity = watchdog.start();
        Upload upload = null;
        boolean handedOver = false;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(request.uri());
            request.headers().forEach(builder::header);
            if (authorization != null) {
                builder.header("Authorization", authorization);
            }
            BodyPublisher publisher = BodyPublishers.noBody();
            if (request.body() != null) {
                upload = new Upload(request, activity);
                publisher = upload.publisher();
            }
            builder.method(request.method(), publisher);
            CompletableFuture<HttpResponse<InputStream>> future =
                    http.sendAsync(builder.build(), BodyHandlers.ofInputStream());
            activity.abortWith(() -> future.cancel(true));
            HttpResponse<InputStream> answer = await(future, request, activity, upload);
            activity.progress();
            InputStream raw = answer.body();
            activity.abortWith(() -> closeQuietly(raw));
            Response response = new Response(request, answer.statusCode(), answer.headers(),
                    new WatchedInputStream(raw, activity, request));
            handedOver = true;
            if (TRANSIENT_STATUSES.contains(response.status())) {
                response.close();
                throw new TransientStoreException(response.describe());
            }
            return response;
        } finally {
            if (upload != null) {
                upload.close();
            }
            if (!handedOver) {
                activity.close();
            }
        }
    }

    private HttpResponse<InputStream> await(CompletableFuture<HttpResponse<InputStream>> future, Request request,
                                            IdleWatchdog.Activity activity, Upload upload) throws IOException {
        try {
            return future.get();
        } catch (CancellationException e) {
            throw idle(request, activity, e);
        } catch (ExecutionException e) {
            throw translate(e.getCause(), request, activity, upload);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new InterruptedIOException(request.describe() + " : interrompu");
        }
    }

    private IOException translate(Throwable cause, Request request, IdleWatchdog.Activity activity, Upload upload) {
        if (upload != null && upload.failure() != null) {
            return upload.failure();
        }
        if (activity.expired()) {
            return idle(request, activity, cause);
        }
        for (Throwable link = cause; link != null; link = link.getCause()) {
            if (link instanceof SSLException) {
                return new IOException(request.describe() + " : connexion TLS refusée (" + link.getMessage() + ")",
                        cause);
            }
        }
        if (cause instanceof HttpConnectTimeoutException) {
            return new TransientStoreException(request.describe() + " : connexion impossible en "
                    + connectTimeout.toSeconds() + " s", cause);
        }
        if (cause instanceof ConnectException) {
            return new TransientStoreException(request.describe() + " : connexion impossible (" + message(cause)
                    + ")", cause);
        }
        if (cause instanceof IOException) {
            return new TransientStoreException(request.describe() + " : échange interrompu (" + message(cause) + ")",
                    cause);
        }
        return new IOException(request.describe() + " : " + message(cause), cause);
    }

    private IOException idle(Request request, IdleWatchdog.Activity activity, Throwable cause) {
        if (!activity.expired()) {
            InterruptedIOException interrupted = new InterruptedIOException(request.describe() + " : abandonné");
            interrupted.initCause(cause);
            return interrupted;
        }
        return new TransientStoreException(request.describe() + " : aucune donnée échangée depuis "
                + seconds(watchdog.idleTimeout()), cause);
    }

    private static String message(Throwable error) {
        for (Throwable link = error; link != null; link = link.getCause()) {
            if (link.getMessage() != null && !link.getMessage().isBlank()) {
                return link.getMessage();
            }
        }
        assert error != null;
        return error.getClass().getSimpleName();
    }

    private static String seconds(Duration duration) {
        long millis = duration.toMillis();
        return millis % 1000 == 0 ? millis / 1000 + " s" : millis + " ms";
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException e) {
            // abandon : rien à récupérer
        }
    }

    // corps envoyé

    /**
     * Corps envoyé : le contenu, ouvert à chaque requête, dont la longueur est vérifiée en même
     * temps qu'il part. L'erreur du contenu lui-même (source illisible, taille fausse) est gardée :
     * c'est elle, et non l'erreur réseau qu'elle provoque, que l'échange rend.
     */
    private static final class Upload extends InputStream {

        private final Request request;
        private final IdleWatchdog.Activity activity;
        private final long expected;
        private InputStream source;
        private long sent;
        private volatile IOException failure;

        Upload(Request request, IdleWatchdog.Activity activity) throws IOException {
            this.request = request;
            this.activity = activity;
            this.expected = request.body().size();
            this.source = request.body().open();
        }

        BodyPublisher publisher() throws IOException {
            if (expected == 0) {
                read();   // vérifie que le contenu est vide : sinon, read lève l'erreur
                return BodyPublishers.noBody();
            }
            AtomicBoolean supplied = new AtomicBoolean();
            return BodyPublishers.fromPublisher(BodyPublishers.ofInputStream(() -> {
                if (supplied.getAndSet(true)) {
                    throw new IllegalStateException("Corps de " + request.describe() + " déjà envoyé");
                }
                return this;
            }), expected);
        }

        IOException failure() {
            return failure;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int read = read(one, 0, 1);
            return read < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte @NotNull [] buffer, int offset, int length) throws IOException {
            if (failure != null) {
                throw failure;
            }
            int read;
            try {
                read = source.read(buffer, offset, length);
            } catch (IOException e) {
                throw fail(e);
            }
            if (read > 0) {
                sent += read;
                activity.progress();
                if (sent > expected) {
                    throw fail(new IOException(request.describe() + " : contenu plus long que les " + expected
                            + " octets annoncés"));
                }
            } else if (read < 0 && sent != expected) {
                throw fail(new IOException(request.describe() + " : contenu incomplet, " + sent
                        + " octets lus au lieu de " + expected));
            }
            return read;
        }

        private IOException fail(IOException error) {
            failure = error;
            return error;
        }

        @Override
        public void close() throws IOException {
            InputStream opened = source;
            source = InputStream.nullInputStream();
            opened.close();
        }
    }

    // corps reçu

    /** Corps reçu, surveillé : chaque octet lu est un progrès ; une coupure est un échec passager. */
    private final class WatchedInputStream extends FilterInputStream {

        private final IdleWatchdog.Activity activity;
        private final Request request;

        WatchedInputStream(InputStream body, IdleWatchdog.Activity activity, Request request) {
            super(body);
            this.activity = activity;
            this.request = request;
        }

        @Override
        public int read() throws IOException {
            int read;
            try {
                read = super.read();
            } catch (IOException e) {
                throw failure(e);
            }
            return progress(read);
        }

        @Override
        public int read(byte @NotNull [] buffer, int offset, int length) throws IOException {
            int read;
            try {
                read = super.read(buffer, offset, length);
            } catch (IOException e) {
                throw failure(e);
            }
            return progress(read);
        }

        private int progress(int read) {
            if (read >= 0) {
                activity.progress();
            } else {
                activity.close();
            }
            return read;
        }

        private IOException failure(IOException error) {
            if (error instanceof TransientStoreException) {
                return error;
            }
            if (activity.expired()) {
                return idle(request, activity, error);
            }
            return new TransientStoreException(request.describe() + " : réception interrompue (" + message(error)
                    + ")", error);
        }

        @Override
        public void close() throws IOException {
            activity.close();
            super.close();
        }
    }
}
