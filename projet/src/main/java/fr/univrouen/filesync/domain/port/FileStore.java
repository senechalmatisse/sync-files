package fr.univrouen.filesync.domain.port;

import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

/**
 * Accès à un côté : dossier local, collection WebDAV ou double de test en mémoire.
 * Tout chemin est relatif à la racine du côté, qui n'est jamais écrite ni supprimée.
 *
 * <p>Contrat commun à toutes les implémentations, vérifié par un même test de contrat
 * ({@code FileStoreContractTest}) :</p>
 * <ul>
 *   <li>{@link #scan} ne rend que fichiers réguliers et dossiers, jamais de lien symbolique ;</li>
 *   <li>{@link #write} exige que le dossier parent existe, rend la date réellement obtenue, et
 *       laisse l'ancien fichier intact si l'écriture échoue ;</li>
 *   <li>{@link #delete} supprime un fichier ou un dossier vide, refuse un dossier non vide, et ne
 *       fait rien si le chemin n'existe pas ;</li>
 *   <li>{@link #createDirectory} exige que le parent existe, et ne fait rien si le dossier existe ;</li>
 *   <li>{@link #read}, {@link #write}, {@link #delete} et {@link #createDirectory} refusent la
 *       racine ({@link RelativePath#ROOT}) par une {@link IllegalArgumentException}.</li>
 * </ul>
 */
public interface FileStore {

    /**
     * Parcourt tout le côté.
     *
     * @param excluded chemins à écarter, avec tout leur contenu
     * @return la racine du côté et toute son arborescence
     * @throws IOException si une partie du côté ne peut pas être lue : un parcours incomplet ferait
     *                     passer des fichiers pour supprimés
     */
    DirectoryEntry scan(PathSpecification excluded) throws IOException;

    /**
     * Ouvre un fichier en lecture.
     *
     * @param path un fichier existant
     * @return son contenu, à fermer par l'appelant
     * @throws IOException si le fichier n'existe pas ou ne peut pas être lu
     */
    InputStream read(RelativePath path) throws IOException;

    /**
     * Crée ou remplace un fichier. Si l'écriture échoue, l'ancien fichier reste intact.
     *
     * @param path         le fichier, dont le dossier parent existe
     * @param content      le contenu, que l'implémentation peut ouvrir de nouveau pour un nouvel essai
     * @param lastModified la date de l'original, à reporter sur la copie
     * @return la date réellement obtenue : un côté peut tronquer la date ou imposer la sienne
     * @throws IOException si l'écriture échoue, ou si le contenu lu n'a pas la taille annoncée
     */
    Instant write(RelativePath path, FileContent content, Instant lastModified) throws IOException;

    /**
     * Supprime un fichier ou un dossier vide ; ne fait rien si le chemin n'existe pas.
     *
     * @param path le chemin à supprimer
     * @throws IOException si le chemin est un dossier non vide ou si la suppression échoue
     */
    void delete(RelativePath path) throws IOException;

    /**
     * Crée un dossier ; ne fait rien s'il existe déjà.
     *
     * @param path le dossier, dont le parent existe
     * @throws IOException si un fichier occupe déjà ce chemin ou si la création échoue
     */
    void createDirectory(RelativePath path) throws IOException;
}
