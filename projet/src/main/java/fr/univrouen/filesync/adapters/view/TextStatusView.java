package fr.univrouen.filesync.adapters.view;

import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;

import java.io.PrintStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * État d'un profil en texte (programme {@code syncstat}) : ses deux côtés, ses réglages,
 * puis chaque entrée du registre avec la date retenue de chaque côté.
 */
public final class TextStatusView implements StatusView {

    private final PrintStream out;
    private final DateTimeFormatter dates;

    /**
     * Crée la vue texte.
     *
     * @param out  la sortie
     * @param zone le fuseau des dates affichées
     */
    public TextStatusView(PrintStream out, ZoneId zone) {
        this.out = Objects.requireNonNull(out, "out");
        this.dates = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone);
    }

    @Override
    public void render(Profile profile) {
        out.println("Profil : " + profile.name());
        out.println("  Côté A : " + profile.sideA());
        out.println("  Côté B : " + profile.sideB());
        out.println("  Exclusions : " + (profile.settings().exclusions().isEmpty()
                ? "aucune" : String.join(", ", profile.settings().exclusions())));
        out.println("  Conflits : " + profile.settings().conflictPolicy().code());
        Registry registry = profile.registry();
        out.println("  Dernier sync : " + registry.lastSync().map(dates::format).orElse("jamais"));
        out.println("Registre : " + registry.size() + " entrée" + (registry.size() > 1 ? "s" : ""));
        for (RegistryEntry entry : registry.entries()) {
            out.println(entry.isDirectory()
                    ? "  " + entry.path() + "/"
                    : "  " + entry.path() + "  (A : " + dates.format(entry.dateA()) + ", B : "
                            + dates.format(entry.dateB()) + ")");
        }
        out.flush();
    }
}
