package fr.univrouen.filesync.domain.change;

import fr.univrouen.filesync.domain.state.EntryType;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.util.Objects;
import java.util.Optional;

/**
 * Classe un côté avec les symboles du sujet ({@link ChangeDetector}) :
 * {@code ⊥} s'il est absent, {@code =} si sa date égale celle du registre pour ce côté, {@code +}
 * sinon. Un dossier n'a pas de date : il est {@code =} si le registre le connaît comme dossier.
 */
public final class StatusClassifier {

    private final ChangeDetector detectorA;
    private final ChangeDetector detectorB;

    /**
     * Crée le classement, avec la comparaison des dates de chaque côté.
     *
     * @param detectorA comparaison des dates du côté A
     * @param detectorB comparaison des dates du côté B
     */
    public StatusClassifier(ChangeDetector detectorA, ChangeDetector detectorB) {
        this.detectorA = Objects.requireNonNull(detectorA, "detectorA");
        this.detectorB = Objects.requireNonNull(detectorB, "detectorB");
    }

    /**
     * Classe un chemin d'un côté : {@code +}, {@code =} ou {@code ⊥}.
     *
     * @param side     le côté classé
     * @param current  l'élément présent de ce côté, vide s'il est absent
     * @param recorded l'entrée du registre pour ce chemin, vide s'il n'y en a pas
     * @return l'état de ce côté
     */
    public FileStatus classify(Side side, Optional<FileNode> current, Optional<RegistryEntry> recorded) {
        if (current.isEmpty()) {
            return FileStatus.ABSENT;
        }
        if (recorded.isEmpty()) {
            return FileStatus.CHANGED;
        }
        RegistryEntry entry = recorded.get();
        boolean unchanged = switch (current.get()) {
            case DirectoryEntry _ -> entry.type() == EntryType.DIRECTORY;
            case FileEntry file -> entry.type() == EntryType.FILE
                    && detector(side).sameDate(file.metadata().lastModified(), entry.date(side).orElseThrow());
        };
        return unchanged ? FileStatus.UNCHANGED : FileStatus.CHANGED;
    }

    private ChangeDetector detector(Side side) {
        return side == Side.A ? detectorA : detectorB;
    }
}
