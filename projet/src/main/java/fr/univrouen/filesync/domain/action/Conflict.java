package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;

import java.util.Objects;
import java.util.Optional;

/**
 * Conflit à résoudre avant toute écriture : le plan le pose, une stratégie de résolution le
 * remplace par une copie ou le laisse en l'état. Exécuté tel quel, il ne fait rien.
 *
 * @param path   le chemin en conflit
 * @param reason la nature du conflit
 * @param nodeA  l'élément du côté A, vide s'il est absent
 * @param nodeB  l'élément du côté B, vide s'il est absent
 */
public record Conflict(RelativePath path, Reason reason, Optional<FileNode> nodeA, Optional<FileNode> nodeB)
        implements SyncAction {

    /** Nature d'un conflit. */
    public enum Reason {

        /** Fichier créé ou modifié des deux côtés depuis le dernier sync, à des dates différentes. */
        CHANGED_ON_BOTH_SIDES("modifié des deux côtés depuis le dernier sync"),

        /** Fichier d'un côté, dossier de l'autre : aucune copie ne le résout sans perte. */
        FILE_AND_DIRECTORY("fichier d'un côté, dossier de l'autre");

        private final String description;

        Reason(String description) {
            this.description = description;
        }

        /**
         * Décrit le conflit pour l'utilisateur.
         *
         * @return la description, à afficher
         */
        public String description() {
            return description;
        }
    }

    /** Vérifie les composants. */
    public Conflict {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(nodeA, "nodeA");
        Objects.requireNonNull(nodeB, "nodeB");
    }

    /**
     * Rend l'élément d'un côté, s'il existe.
     *
     * @param side un côté
     * @return l'élément de ce côté, vide s'il est absent
     */
    public Optional<FileNode> node(Side side) {
        return side == Side.A ? nodeA : nodeB;
    }

    /**
     * Résolution qui garde la version d'un côté et la copie sur l'autre.
     *
     * @param side le côté dont la version est gardée
     * @return la copie qui résout le conflit, vide si une copie ne peut pas le résoudre
     */
    public Optional<SyncAction> keep(Side side) {
        if (reason != Reason.CHANGED_ON_BOTH_SIDES) {
            return Optional.empty();
        }
        if (node(side).orElse(null) instanceof FileEntry file) {
            return Optional.of(new CopyFile(path, side, file.metadata()));
        }
        return Optional.empty();
    }

    /**
     * Désigne le côté dont la version est la plus récente.
     *
     * @return le côté dont la version est la plus récente, vide si le conflit n'oppose pas deux
     *         fichiers ou si leurs dates sont égales
     */
    public Optional<Side> newerSide() {
        if (reason == Reason.CHANGED_ON_BOTH_SIDES
                && nodeA.orElse(null) instanceof FileEntry a && nodeB.orElse(null) instanceof FileEntry b) {
            int order = a.metadata().lastModified().compareTo(b.metadata().lastModified());
            if (order != 0) {
                return Optional.of(order > 0 ? Side.A : Side.B);
            }
        }
        return Optional.empty();
    }

    /**
     * Résolution qui garde les deux versions : celle de {@code kept} sous le nom d'origine, l'autre
     * sous {@code copyPath}, des deux côtés.
     *
     * @param kept     le côté dont la version garde le nom d'origine
     * @param copyPath le nom de l'autre version, libre des deux côtés, dans le même dossier
     * @return l'action qui résout le conflit, vide si le conflit n'oppose pas deux fichiers
     */
    public Optional<SyncAction> keepBoth(Side kept, RelativePath copyPath) {
        if (reason == Reason.CHANGED_ON_BOTH_SIDES
                && node(kept).orElse(null) instanceof FileEntry keptFile
                && node(kept.other()).orElse(null) instanceof FileEntry asideFile) {
            return Optional.of(new KeepBothVersions(path, kept, copyPath, keptFile.metadata(), asideFile.metadata()));
        }
        return Optional.empty();
    }

    @Override
    public ActionResult execute(Replicas replicas) {
        return new ActionResult.Skipped(this, "conflit non résolu : " + reason.description());
    }
}
