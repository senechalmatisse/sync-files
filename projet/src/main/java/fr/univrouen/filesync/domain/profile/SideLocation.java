package fr.univrouen.filesync.domain.profile;

import org.jetbrains.annotations.NotNull;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;

/**
 * Emplacement d'un côté : un dossier local ({@code file:///home/u/A/}) ou une collection WebDAV
 * ({@code https://serveur/dav/A/}). Le schéma de l'URI choisit la fabrique qui ouvrira le côté.
 *
 * <p>Value Object normalisé : URI absolue et hiérarchique, schéma en minuscules, segments
 * {@code .} et {@code ..} résolus, chemin terminé par {@code /}. Sans identifiants, requête ni
 * fragment : un mot de passe n'a rien à faire dans un fichier {@code p.sync}.</p>
 *
 * @param uri l'URI normalisée
 */
public record SideLocation(URI uri) {

    /**
     * Normalise l'URI.
     *
     * @throws IllegalArgumentException si l'URI est relative, opaque, sans chemin absolu, ou si
     *                                  elle porte des identifiants, une requête ou un fragment
     */
    public SideLocation {
        uri = normalize(Objects.requireNonNull(uri, "uri"));
    }

    /**
     * Crée l'emplacement d'un côté, après normalisation de l'URI.
     *
     * @param uri une URI, par exemple {@code file:///home/u/A}
     * @return l'emplacement normalisé
     * @throws IllegalArgumentException si l'URI ne convient pas
     */
    public static SideLocation of(URI uri) {
        return new SideLocation(uri);
    }

    /**
     * Rend le schéma de l'URI.
     *
     * @return le schéma, en minuscules : {@code file}, {@code http}, {@code https}…
     */
    public String scheme() {
        return uri.getScheme();
    }

    /**
     * Deux côtés se chevauchent s'ils désignent le même dossier ou si l'un contient l'autre : une
     * synchronisation dupliquerait alors l'arborescence à chaque passage.
     *
     * @param other un autre emplacement
     * @return {@code true} si les deux emplacements sont égaux ou imbriqués
     */
    public boolean overlaps(SideLocation other) {
        if (!scheme().equals(other.scheme()) || !authority(uri).equals(authority(other.uri))) {
            return false;
        }
        String mine = uri.getPath();
        String theirs = other.uri.getPath();
        return mine.startsWith(theirs) || theirs.startsWith(mine);
    }

    @Override
    @NotNull
    public String toString() {
        return uri.toString();
    }

    private static URI normalize(URI uri) {
        if (!uri.isAbsolute() || uri.isOpaque()) {
            throw new IllegalArgumentException("URI absolue attendue, par exemple file:///home/u/A/ : " + uri);
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("Identifiants interdits dans l'URI d'un côté : " + uri.getHost());
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Ni requête ni fragment dans l'URI d'un côté : " + uri);
        }
        String path = uri.normalize().getPath();
        if (path == null || !path.startsWith("/") || path.equals("/..") || path.startsWith("/../")) {
            throw new IllegalArgumentException("Chemin absolu attendu dans l'URI : " + uri);
        }
        if (!path.endsWith("/")) {
            path = path + "/";
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String authority = uri.getAuthority() == null ? "" : uri.getAuthority();
        try {
            return new URI(scheme, authority, path, null, null);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("URI invalide : " + uri, e);
        }
    }

    private static String authority(URI uri) {
        return uri.getRawAuthority() == null ? "" : uri.getRawAuthority().toLowerCase(Locale.ROOT);
    }
}
