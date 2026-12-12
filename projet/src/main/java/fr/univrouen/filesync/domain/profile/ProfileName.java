package fr.univrouen.filesync.domain.profile;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Nom d'un profil, qui devient le nom du fichier {@code <nom>.sync}. Limité à
 * {@code [A-Za-z0-9_-]{1,64}} : un nom ne peut ni sortir du dossier d'état ni désigner un
 * fichier spécial.
 *
 * @param value le nom
 */
public record ProfileName(String value) {

    private static final Pattern ALLOWED = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /**
     * Vérifie le nom.
     *
     * @throws IllegalArgumentException si le nom contient d'autres caractères ou dépasse 64 caractères
     */
    public ProfileName {
        Objects.requireNonNull(value, "value");
        if (!ALLOWED.matcher(value).matches()) {
            throw new IllegalArgumentException("Nom de profil invalide : \"" + value
                    + "\" (1 à 64 caractères parmi lettres sans accent, chiffres, - et _)");
        }
    }

    @Override
    @NotNull
    public String toString() {
        return value;
    }
}
