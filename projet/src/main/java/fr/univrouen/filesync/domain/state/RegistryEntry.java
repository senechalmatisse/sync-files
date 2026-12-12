package fr.univrouen.filesync.domain.state;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Ce que le registre retient d'un chemin après le dernier sync réussi : sa nature et, pour un
 * fichier, sa date de modification de chaque côté.
 *
 * <p>Les deux dates sont égales entre deux dossiers locaux. Elles diffèrent quand un côté impose
 * sa propre date, comme un serveur WebDAV qui ignore la date envoyée : comparer chaque côté à sa
 * propre date garde la comparaison exacte. Un dossier n'a pas de date : seule sa présence compte.</p>
 *
 * @param path  chemin de l'élément, jamais la racine
 * @param type  fichier ou dossier
 * @param dateA date du fichier dans A, {@code null} pour un dossier
 * @param dateB date du fichier dans B, {@code null} pour un dossier
 */
public record RegistryEntry(RelativePath path, EntryType type, Instant dateA, Instant dateB) {

    /**
     * Vérifie les composants.
     *
     * @throws IllegalArgumentException si le chemin est la racine, s'il manque une date à un
     *                                  fichier ou si un dossier porte une date
     */
    public RegistryEntry {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        if (path.isRoot()) {
            throw new IllegalArgumentException("La racine n'a pas d'entrée dans le registre");
        }
        boolean dated = dateA != null && dateB != null;
        boolean undated = dateA == null && dateB == null;
        if (type == EntryType.FILE && !dated) {
            throw new IllegalArgumentException("Un fichier du registre a une date de chaque côté : " + path);
        }
        if (type == EntryType.DIRECTORY && !undated) {
            throw new IllegalArgumentException("Un dossier du registre n'a pas de date : " + path);
        }
    }

    /**
     * Crée l'entrée d'un fichier.
     *
     * @param path  chemin du fichier
     * @param dateA date du fichier dans A
     * @param dateB date du fichier dans B
     * @return l'entrée d'un fichier
     */
    public static RegistryEntry file(RelativePath path, Instant dateA, Instant dateB) {
        return new RegistryEntry(path, EntryType.FILE, dateA, dateB);
    }

    /**
     * Crée l'entrée d'un dossier.
     *
     * @param path chemin du dossier
     * @return l'entrée d'un dossier
     */
    public static RegistryEntry directory(RelativePath path) {
        return new RegistryEntry(path, EntryType.DIRECTORY, null, null);
    }

    /**
     * Rend la date d'un côté.
     *
     * @param side un côté
     * @return la date retenue pour ce côté, vide pour un dossier
     */
    public Optional<Instant> date(Side side) {
        return Optional.ofNullable(side == Side.A ? dateA : dateB);
    }

    /**
     * Indique si l'entrée est un dossier.
     *
     * @return {@code true} pour un dossier
     */
    public boolean isDirectory() {
        return type == EntryType.DIRECTORY;
    }
}
