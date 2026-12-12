package fr.univrouen.filesync.domain.state;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Chemin d'un fichier ou d'un dossier, relatif à la racine d'un côté : {@code docs/notes.txt}
 * désigne le même élément dans A et dans B.
 *
 * <p>Value Object : segments séparés par {@code /}, jamais absolu, sans segment vide,
 * {@code .} ni {@code ..}. La racine est le chemin vide {@link #ROOT}. L'ordre naturel compare
 * les segments un à un : un dossier précède toujours son contenu.</p>
 *
 * <p>Un nom ne contient ni caractère de contrôle (U+0000 à U+001F, U+007F), ni demi-paire de
 * substitution, ni U+FFFE ou U+FFFF : tout chemin s'écrit donc tel quel dans le registre
 * ({@code p.sync}, en XML 1.0), et un message d'erreur qui le cite ne peut pas piloter le
 * terminal.</p>
 *
 * @param value le chemin, par exemple {@code docs/notes.txt}, ou {@code ""} pour la racine
 */
public record RelativePath(String value) implements Comparable<RelativePath> {

    /** La racine d'un côté. */
    public static final RelativePath ROOT = new RelativePath("");

    /**
     * Vérifie le chemin.
     *
     * @throws IllegalArgumentException si le chemin est absolu, contient un segment vide,
     *                                  {@code .}, {@code ..} ou un caractère interdit
     */
    public RelativePath {
        Objects.requireNonNull(value, "value");
        if (!value.isEmpty()) {
            for (String segment : value.split("/", -1)) {
                checkSegment(segment, value);
            }
        }
    }

    /**
     * Crée un chemin relatif.
     *
     * @param path le chemin, par exemple {@code docs/notes.txt}
     * @return le chemin relatif correspondant
     * @throws IllegalArgumentException si le chemin est invalide
     */
    public static RelativePath of(String path) {
        return path.isEmpty() ? ROOT : new RelativePath(path);
    }

    /**
     * Indique si le chemin est la racine.
     *
     * @return {@code true} pour la racine
     */
    public boolean isRoot() {
        return value.isEmpty();
    }

    /**
     * Rend les segments du chemin.
     *
     * @return les segments du chemin, vide pour la racine
     */
    public List<String> segments() {
        return isRoot() ? List.of() : List.of(value.split("/"));
    }

    /**
     * Rend le dernier segment.
     *
     * @return le dernier segment, vide pour la racine
     */
    public String name() {
        return value.substring(value.lastIndexOf('/') + 1);
    }

    /**
     * Rend le nombre de segments.
     *
     * @return le nombre de segments, 0 pour la racine
     */
    public int depth() {
        return segments().size();
    }

    /**
     * Rend le dossier parent.
     *
     * @return le dossier parent, vide pour la racine
     */
    public Optional<RelativePath> parent() {
        if (isRoot()) {
            return Optional.empty();
        }
        int slash = value.lastIndexOf('/');
        return Optional.of(slash < 0 ? ROOT : new RelativePath(value.substring(0, slash)));
    }

    /**
     * Rend le chemin d'un élément de ce dossier.
     *
     * @param name nom d'un élément de ce dossier, sans {@code /}
     * @return le chemin de cet élément
     * @throws IllegalArgumentException si le nom est invalide
     */
    public RelativePath resolve(String name) {
        checkSegment(name, name);
        return new RelativePath(isRoot() ? name : value + "/" + name);
    }

    /**
     * Indique si ce chemin contient un autre chemin.
     *
     * @param other un autre chemin
     * @return {@code true} si {@code other} se trouve sous ce chemin, à n'importe quelle profondeur
     */
    public boolean isAncestorOf(RelativePath other) {
        if (equals(other)) {
            return false;
        }
        return isRoot() || other.value.startsWith(value + "/");
    }

    @Override
    public int compareTo(RelativePath other) {
        List<String> mine = segments();
        List<String> theirs = other.segments();
        for (int i = 0; i < Math.min(mine.size(), theirs.size()); i++) {
            int order = mine.get(i).compareTo(theirs.get(i));
            if (order != 0) {
                return order;
            }
        }
        return Integer.compare(mine.size(), theirs.size());
    }

    @Override
    @NotNull
    public String toString() {
        return value;
    }

    /**
     * Rend un texte affichable sans risque dans un message.
     *
     * @param text un texte quelconque, par exemple un nom de fichier refusé
     * @return le texte où chaque caractère interdit dans un chemin est remplacé par
     *         {@code \}{@code uXXXX} : affichable sans risque dans un message
     */
    public static String printable(String text) {
        StringBuilder printable = new StringBuilder(text.length());
        text.codePoints().forEach(codePoint -> {
            if (forbidden(codePoint)) {
                printable.append(String.format("\\u%04X", codePoint));
            } else {
                printable.appendCodePoint(codePoint);
            }
        });
        return printable.toString();
    }

    private static void checkSegment(String segment, String path) {
        if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.indexOf('/') >= 0) {
            throw new IllegalArgumentException("Chemin relatif invalide : \"" + printable(path) + "\"");
        }
        int forbidden = segment.codePoints().filter(RelativePath::forbidden).findFirst().orElse(-1);
        if (forbidden >= 0) {
            throw new IllegalArgumentException(String.format(
                    "Caractère U+%04X interdit dans un nom de fichier : \"%s\"", forbidden, printable(path)));
        }
    }

    /** Caractères de contrôle, demi-paires de substitution et non-caractères U+FFFE et U+FFFF. */
    private static boolean forbidden(int codePoint) {
        return codePoint < 0x20 || codePoint == 0x7F
                || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)
                || codePoint == 0xFFFE || codePoint == 0xFFFF;
    }
}
