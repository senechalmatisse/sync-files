package fr.univrouen.filesync.adapters.view;

import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;

import java.io.PrintStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * État d'un profil en JSON ({@code syncstat --format json}), pour un script ou un autre
 * programme. Exemple :
 *
 * <pre>{@code
 * {
 *   "format": 1,
 *   "profile": "p",
 *   "sides": {
 *     "A": "file:///home/alice/A/",
 *     "B": "file:///home/alice/B/"
 *   },
 *   "exclusions": ["*.tmp"],
 *   "onConflict": "ask",
 *   "lastSync": "2026-12-10T12:00:00Z",
 *   "entries": [
 *     {"path": "docs", "type": "directory"},
 *     {"path": "docs/notes.txt", "type": "file", "dateA": "2026-12-01T10:00:00Z", "dateB": "2026-12-01T10:00:00Z"}
 *   ]
 * }
 * }</pre>
 *
 * <p>Les dates sont en ISO 8601 et en UTC, comme dans {@code p.sync} ; {@code lastSync} vaut
 * {@code null} avant le premier sync. {@code format} change si un champ change de sens.</p>
 */
public final class JsonStatusView implements StatusView {

    /** Version du format de sortie. */
    public static final int FORMAT = 1;

    private final PrintStream out;

    /**
     * Crée la vue JSON.
     *
     * @param out la sortie
     */
    public JsonStatusView(PrintStream out) {
        this.out = Objects.requireNonNull(out, "out");
    }

    @Override
    public void render(Profile profile) {
        Registry registry = profile.registry();
        List<String> entries = new ArrayList<>();
        for (RegistryEntry entry : registry.entries()) {
            entries.add(entry(entry));
        }
        out.println("{\n"
                + "  \"format\": " + FORMAT + ",\n"
                + "  \"profile\": " + Json.string(profile.name().value()) + ",\n"
                + "  \"sides\": {\n"
                + "    \"A\": " + Json.string(profile.sideA().toString()) + ",\n"
                + "    \"B\": " + Json.string(profile.sideB().toString()) + "\n"
                + "  },\n"
                + "  \"exclusions\": " + Json.strings(profile.settings().exclusions()) + ",\n"
                + "  \"onConflict\": " + Json.string(profile.settings().conflictPolicy().code()) + ",\n"
                + "  \"lastSync\": " + registry.lastSync().map(Instant::toString).map(Json::string).orElse("null")
                + ",\n"
                + "  \"entries\": " + (entries.isEmpty() ? "[]" : "[\n    " + String.join(",\n    ", entries) + "\n  ]")
                + "\n}");
        out.flush();
    }

    private static String entry(RegistryEntry entry) {
        String path = "{\"path\": " + Json.string(entry.path().value());
        return entry.isDirectory()
                ? path + ", \"type\": \"directory\"}"
                : path + ", \"type\": \"file\", \"dateA\": " + Json.string(entry.dateA().toString())
                        + ", \"dateB\": " + Json.string(entry.dateB().toString()) + "}";
    }
}
