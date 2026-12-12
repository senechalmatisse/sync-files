package fr.univrouen.filesync.adapters.console;

import fr.univrouen.filesync.application.conflict.ConflictResolutionStrategy;
import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Demande à l'utilisateur le sens de la copie pour chaque conflit : garder
 * la version de A, celle de B, ou ignorer le conflit en appuyant sur Entrée.
 *
 * <p>Sans réponse possible, quand l'entrée est fermée (aucun terminal, tâche planifiée, entrée
 * redirigée depuis un fichier vide), chaque conflit restant est ignoré sans bloquer le sync : les
 * autres fichiers sont synchronisés et le code retour vaut 3.</p>
 */
public final class InteractiveConflictStrategy implements ConflictResolutionStrategy {

    private static final int ATTEMPTS = 3;

    private final BufferedReader answers;
    private final PrintStream out;
    private final DateTimeFormatter dates;
    private boolean inputClosed;

    /**
     * Crée la stratégie qui pose la question dans le terminal.
     *
     * @param answers l'entrée où lire les réponses, en général l'entrée standard
     * @param out     la sortie où poser les questions
     * @param zone    le fuseau des dates affichées
     */
    public InteractiveConflictStrategy(Reader answers, PrintStream out, ZoneId zone) {
        this.answers = new BufferedReader(Objects.requireNonNull(answers, "answers"));
        this.out = Objects.requireNonNull(out, "out");
        this.dates = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone);
    }

    @Override
    public Optional<SyncAction> resolve(Conflict conflict) {
        out.println("Conflit sur " + conflict.path() + " : " + conflict.reason().description());
        for (Side side : Side.values()) {
            out.println("  " + side + " : " + describe(conflict.node(side)));
        }
        if (conflict.reason() != Conflict.Reason.CHANGED_ON_BOTH_SIDES) {
            out.println("  Aucune copie ne le résout sans perte : renommez l'un des deux, puis relancez sync.");
            return Optional.empty();
        }
        for (int attempt = 1; attempt <= ATTEMPTS && !inputClosed; attempt++) {
            out.print("  Garder [A] la version de A, [B] celle de B, ou [Entrée] ignorer ? ");
            out.flush();
            String answer = readAnswer();
            if (answer == null) {
                break;
            }
            switch (answer.strip().toUpperCase(Locale.ROOT)) {
                case "A" -> {
                    return keep(conflict, Side.A);
                }
                case "B" -> {
                    return keep(conflict, Side.B);
                }
                case "" -> {
                    out.println("  Conflit ignoré : les deux versions restent en place.");
                    return Optional.empty();
                }
                default -> out.println("  Réponse non comprise : « " + RelativePath.printable(answer) + " »");
            }
        }
        if (inputClosed) {
            out.println("  Aucune réponse possible (entrée fermée) : conflit ignoré, les deux versions restent en place.");
        } else {
            out.println("  Conflit ignoré après " + ATTEMPTS + " réponses non comprises.");
        }
        return Optional.empty();
    }

    private Optional<SyncAction> keep(Conflict conflict, Side side) {
        out.println("  Version de " + side + " gardée : elle sera copiée sur " + side.other() + ".");
        return conflict.keep(side);
    }

    /** @return la réponse, ou {@code null} si l'entrée est fermée ou illisible */
    private String readAnswer() {
        try {
            String line = answers.readLine();
            if (line == null) {
                inputClosed = true;
                out.println();
            }
            return line;
        } catch (IOException e) {
            inputClosed = true;
            out.println();
            return null;
        }
    }

    private String describe(Optional<FileNode> node) {
        return node.map(fileNode -> switch (fileNode) {
            case FileEntry file -> "fichier modifié le " + dates.format(file.metadata().lastModified())
                    + ", " + file.metadata().size() + " octet" + (file.metadata().size() > 1 ? "s" : "");
            case DirectoryEntry _ -> "dossier";
        }).orElse("absent");
    }
}
