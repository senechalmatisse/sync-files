package fr.univrouen.filesync.domain.profile;

import java.io.Serial;
import java.util.List;

/**
 * Profil refusé par {@link Profile.Builder#build()}, avec tous les problèmes relevés en une fois.
 */
public final class InvalidProfileException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Les problèmes relevés, dans l'ordre ; un tableau, pour que l'exception reste sérialisable. */
    private final String[] problems;

    /**
     * Crée l'exception à partir des problèmes relevés.
     *
     * @param problems les problèmes relevés, au moins un
     */
    public InvalidProfileException(List<String> problems) {
        super("Profil invalide : " + String.join(" ; ", problems));
        this.problems = problems.toArray(String[]::new);
    }

    /**
     * Rend les problèmes relevés.
     *
     * @return les problèmes relevés, dans l'ordre
     */
    public List<String> problems() {
        return List.of(problems);
    }
}
