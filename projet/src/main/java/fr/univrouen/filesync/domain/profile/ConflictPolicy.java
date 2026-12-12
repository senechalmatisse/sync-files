package fr.univrouen.filesync.domain.profile;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Politique de résolution des conflits d'un profil, attribut {@code on-conflict} de {@code p.sync}.
 */
public enum ConflictPolicy {

    /** Demander le sens de la copie. */
    ASK("ask"),

    /** Garder la version la plus récente. */
    NEWEST("newest"),

    /** Garder les deux versions, la version écartée sous un autre nom. */
    KEEP_BOTH("keep-both"),

    /** Garder la version de A. */
    PREFER_A("prefer-a"),

    /** Garder la version de B. */
    PREFER_B("prefer-b"),

    /** Ne rien copier et signaler le conflit. */
    SKIP("skip");

    private final String code;

    ConflictPolicy(String code) {
        this.code = code;
    }

    /**
     * Rend le code de la politique.
     *
     * @return le code écrit dans {@code p.sync} et accepté par {@code --on-conflict}
     */
    public String code() {
        return code;
    }

    /**
     * Retrouve une politique d'après son code.
     *
     * @param code un code, par exemple {@code keep-both}
     * @return la politique correspondante
     * @throws IllegalArgumentException si le code est inconnu
     */
    public static ConflictPolicy fromCode(String code) {
        for (ConflictPolicy policy : values()) {
            if (policy.code.equals(code)) {
                return policy;
            }
        }
        throw new IllegalArgumentException("Politique de conflit inconnue : \"" + code + "\" (attendu : "
                + Arrays.stream(values()).map(ConflictPolicy::code).collect(Collectors.joining(", ")) + ")");
    }
}
