package fr.univrouen.filesync.domain.filter;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Chemins exclus décrits par des motifs glob, comme ceux d'un profil ({@code *.tmp},
 * {@code build}, {@code docs/**}).
 *
 * <ul>
 *   <li>un motif sans {@code /} porte sur le nom, à toute profondeur : {@code *.tmp} exclut
 *       {@code a.tmp} et {@code docs/b.tmp} ;</li>
 *   <li>un motif qui contient {@code /} ou qui commence par {@code /} porte sur le chemin depuis
 *       la racine : {@code docs/*.md} exclut {@code docs/a.md} mais pas {@code x/docs/a.md}, et
 *       {@code /notes.txt} n'exclut que le fichier de la racine ;</li>
 *   <li>un dossier exclu l'est avec tout son contenu ;</li>
 *   <li>{@code *} et {@code ?} ne franchissent pas {@code /}, {@code **} si ; {@code [abc]},
 *       {@code [!abc]} et {@code {a,b}} sont acceptés ; {@code \} protège le caractère suivant.</li>
 * </ul>
 */
public final class GlobSpecification implements PathSpecification {

    private static final String REGEX_SPECIALS = "\\.^$|?*+()[]{}";

    private final List<String> globs;
    private final List<Pattern> namePatterns;
    private final List<Pattern> pathPatterns;

    private GlobSpecification(List<String> globs, List<Pattern> namePatterns, List<Pattern> pathPatterns) {
        this.globs = List.copyOf(globs);
        this.namePatterns = List.copyOf(namePatterns);
        this.pathPatterns = List.copyOf(pathPatterns);
    }

    /**
     * Crée le critère des chemins qui correspondent à l'un des motifs.
     *
     * @param globs les motifs
     * @return la spécification qui exclut les chemins correspondant à l'un des motifs
     * @throws IllegalArgumentException si un motif est vide ou mal formé
     */
    public static GlobSpecification of(Collection<String> globs) {
        List<Pattern> names = new ArrayList<>();
        List<Pattern> paths = new ArrayList<>();
        for (String glob : globs) {
            String pattern = trimSlashes(glob);
            if (pattern.isBlank()) {
                throw new IllegalArgumentException("Motif d'exclusion vide : \"" + glob + "\"");
            }
            boolean anchored = glob.startsWith("/") || pattern.indexOf('/') >= 0;
            (anchored ? paths : names).add(toRegex(pattern, glob));
        }
        return new GlobSpecification(new ArrayList<>(globs), names, paths);
    }

    /**
     * Rend les motifs, tels qu'ils ont été donnés.
     *
     * @return les motifs, tels qu'ils ont été donnés
     */
    public List<String> globs() {
        return globs;
    }

    @Override
    public boolean isSatisfiedBy(RelativePath path) {
        for (RelativePath current = path; !current.isRoot(); current = current.parent().orElseThrow()) {
            if (matches(current)) {
                return true;
            }
        }
        return false;
    }

    private boolean matches(RelativePath path) {
        for (Pattern pattern : namePatterns) {
            if (pattern.matcher(path.name()).matches()) {
                return true;
            }
        }
        for (Pattern pattern : pathPatterns) {
            if (pattern.matcher(path.value()).matches()) {
                return true;
            }
        }
        return false;
    }

    private static String trimSlashes(String glob) {
        int start = 0;
        int end = glob.length();
        while (start < end && glob.charAt(start) == '/') {
            start++;
        }
        while (end > start && glob.charAt(end - 1) == '/') {
            end--;
        }
        return glob.substring(start, end);
    }

    private static Pattern toRegex(String glob, String original) {
        StringBuilder regex = new StringBuilder();
        boolean inGroup = false;
        int i = 0;
        while (i < glob.length()) {
            char c = glob.charAt(i);
            if (c == '*' && i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                boolean directories = i + 2 < glob.length() && glob.charAt(i + 2) == '/';
                regex.append(directories ? "(?:[^/]+/)*" : ".*");
                i += directories ? 3 : 2;
                continue;
            }
            switch (c) {
                case '*' -> regex.append("[^/]*");
                case '?' -> regex.append("[^/]");
                case '[' -> {
                    int close = glob.indexOf(']', i + 1);
                    String content = close < 0 ? "" : glob.substring(i + 1, close);
                    if (content.isEmpty() || content.equals("!")) {
                        throw invalid(original, "classe de caractères [..] vide ou non fermée");
                    }
                    regex.append('[');
                    if (content.startsWith("!")) {
                        regex.append('^');
                        content = content.substring(1);
                    }
                    for (char member : content.toCharArray()) {
                        if ("\\[]^&".indexOf(member) >= 0) {
                            regex.append('\\');
                        }
                        regex.append(member);
                    }
                    regex.append(']');
                    i = close;
                }
                case '{' -> {
                    if (inGroup) {
                        throw invalid(original, "accolades imbriquées");
                    }
                    inGroup = true;
                    regex.append("(?:");
                }
                case '}' -> {
                    if (!inGroup) {
                        throw invalid(original, "} sans {");
                    }
                    inGroup = false;
                    regex.append(')');
                }
                case ',' -> regex.append(inGroup ? "|" : ",");
                case '\\' -> {
                    if (i + 1 >= glob.length()) {
                        throw invalid(original, "\\ final");
                    }
                    i++;
                    appendLiteral(regex, glob.charAt(i));
                }
                default -> appendLiteral(regex, c);
            }
            i++;
        }
        if (inGroup) {
            throw invalid(original, "{ sans }");
        }
        return Pattern.compile(regex.toString());
    }

    private static void appendLiteral(StringBuilder regex, char c) {
        if (REGEX_SPECIALS.indexOf(c) >= 0) {
            regex.append('\\');
        }
        regex.append(c);
    }

    private static IllegalArgumentException invalid(String glob, String reason) {
        return new IllegalArgumentException("Motif d'exclusion invalide \"" + glob + "\" : " + reason);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof GlobSpecification specification && globs.equals(specification.globs);
    }

    @Override
    public int hashCode() {
        return globs.hashCode();
    }

    @Override
    public String toString() {
        return "GlobSpecification" + globs;
    }
}
