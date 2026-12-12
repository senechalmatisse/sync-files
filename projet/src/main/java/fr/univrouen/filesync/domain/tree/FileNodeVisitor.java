package fr.univrouen.filesync.domain.tree;

/**
 * Traitement d'une arborescence sans modifier ses classes. Chaque type d'élément a sa
 * méthode : un visiteur distingue fichiers et dossiers sans test de type.
 *
 * @param <R> type du résultat
 */
public interface FileNodeVisitor<R> {

    /**
     * Visite un fichier.
     *
     * @param file un fichier
     * @return le résultat pour ce fichier
     */
    R visitFile(FileEntry file);

    /**
     * Visite un dossier ; c'est au visiteur de parcourir ses enfants s'il en a besoin.
     *
     * @param directory un dossier
     * @return le résultat pour ce dossier
     */
    R visitDirectory(DirectoryEntry directory);
}
