package fr.univrouen.filesync.domain.tree;

/**
 * Bilan chiffré d'une arborescence, affiché au début d'un sync détaillé ({@code --verbose}).
 *
 * @param files       nombre de fichiers
 * @param directories nombre de dossiers, racine exclue
 * @param bytes       taille cumulée des fichiers, en octets
 */
public record Statistics(long files, long directories, long bytes) {

    /** Bilan d'une arborescence vide. */
    public static final Statistics ZERO = new Statistics(0, 0, 0);

    /**
     * Additionne deux bilans.
     *
     * @param other un autre bilan
     * @return la somme des deux bilans
     */
    public Statistics plus(Statistics other) {
        return new Statistics(files + other.files, directories + other.directories, bytes + other.bytes);
    }
}
