package fr.univrouen.filesync.domain.tree;

import fr.univrouen.filesync.domain.state.RelativePath;

/**
 * Élément de l'arborescence d'un côté : un fichier ou un dossier.
 *
 * <p>L'interface est scellée : un visiteur traite exactement deux cas, et la double répartition
 * de {@link #accept(FileNodeVisitor)} appelle la bonne méthode sans test de type.</p>
 */
public sealed interface FileNode permits FileEntry, DirectoryEntry {

    /**
     * Rend le chemin de l'élément.
     *
     * @return le chemin de l'élément, relatif à la racine du côté
     */
    RelativePath path();

    /**
     * Double répartition : appelle {@link FileNodeVisitor#visitFile(FileEntry)} ou
     * {@link FileNodeVisitor#visitDirectory(DirectoryEntry)}.
     *
     * @param visitor le visiteur
     * @param <R>     type du résultat du visiteur
     * @return le résultat du visiteur
     */
    <R> R accept(FileNodeVisitor<R> visitor);
}
