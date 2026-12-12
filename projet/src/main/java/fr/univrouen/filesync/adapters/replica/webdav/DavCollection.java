package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * La collection WebDAV d'un côté : son origine ({@code https://hote:port}), ses segments décodés,
 * et les URL de ce qu'elle contient. Chaque URL est construite à partir d'un {@link RelativePath},
 * segment par segment ({@link DavPaths}) : aucune requête ne sort de la collection.
 *
 * @param origin   schéma et autorité, par exemple {@code https://cloud.example.org}
 * @param segments segments décodés du chemin de la collection
 * @param display  l'emplacement tel que l'utilisateur l'a donné, pour les messages
 */
record DavCollection(String origin, List<String> segments, String display) {

    /** Vérifie les composants. */
    DavCollection {
        Objects.requireNonNull(origin, "origin");
        segments = List.copyOf(segments);
        Objects.requireNonNull(display, "display");
    }

    /**
     * @param location l'emplacement du côté, en {@code http:} ou {@code https:}
     * @return sa collection
     * @throws IllegalArgumentException si l'emplacement n'est pas une URL WebDAV utilisable
     */
    static DavCollection of(SideLocation location) {
        URI uri = location.uri();
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("Emplacement non WebDAV : " + location);
        }
        if (uri.getHost() == null) {
            throw new IllegalArgumentException("Emplacement WebDAV sans machine : " + location);
        }
        try {
            return new DavCollection(scheme + "://" + uri.getRawAuthority(), DavPaths.segments(uri.getRawPath()),
                    location.toString());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Emplacement WebDAV invalide : " + location
                    + " (" + e.getMessage() + ")", e);
        }
    }

    /**
     * @param path       un chemin du côté, la racine comprise
     * @param collection {@code true} pour une collection : l'URL se termine alors par {@code /}
     * @return son URL
     */
    URI uri(RelativePath path, boolean collection) {
        StringJoiner joined = new StringJoiner("/", origin + "/", collection || path.isRoot() ? "/" : "");
        for (String segment : segmentsOf(path)) {
            joined.add(DavPaths.encodeSegment(segment));
        }
        String text = joined.toString();
        return URI.create(text.endsWith("//") ? text.substring(0, text.length() - 1) : text);
    }

    /**
     * @param path un chemin du côté
     * @return les segments complets de son URL, ceux de la collection d'abord
     */
    List<String> segmentsOf(RelativePath path) {
        List<String> all = new ArrayList<>(segments);
        all.addAll(path.segments());
        return all;
    }

    /**
     * @param path un chemin du côté
     * @return son emplacement lisible, pour un message
     */
    String display(RelativePath path) {
        return display + path.value();
    }
}
