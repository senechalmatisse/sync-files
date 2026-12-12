package fr.univrouen.filesync.adapters.view;

import fr.univrouen.filesync.domain.profile.Profile;

import java.io.PrintStream;
import java.util.Objects;

/**
 * Confirmation de {@code new-profile} en texte : le profil et ses deux côtés.
 */
public final class TextCreationView implements CreationView {

    private final PrintStream out;

    /**
     * Crée la vue texte.
     *
     * @param out la sortie
     */
    public TextCreationView(PrintStream out) {
        this.out = Objects.requireNonNull(out, "out");
    }

    @Override
    public void created(Profile profile, boolean replaced) {
        out.println(replaced
                ? "Profil " + profile.name() + " remplacé : son registre repart vide."
                : "Profil " + profile.name() + " créé, avec un registre vide.");
        out.println("  A : " + profile.sideA());
        out.println("  B : " + profile.sideB());
        if (!profile.settings().exclusions().isEmpty()) {
            out.println("  Exclusions : " + String.join(", ", profile.settings().exclusions()));
        }
        out.println("  Conflits : " + profile.settings().conflictPolicy().code());
        out.flush();
    }
}
