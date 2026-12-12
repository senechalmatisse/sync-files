package fr.univrouen.filesync.domain.port;

import java.io.IOException;
import java.io.InputStream;

/**
 * Contenu à écrire, que l'on peut ouvrir plusieurs fois : un flux déjà lu ne se relit pas, alors
 * qu'un envoi réseau interrompu doit pouvoir repartir du début.
 */
public interface FileContent {

    /**
     * Ouvre le contenu.
     *
     * @return un nouveau flux sur le contenu, à fermer par l'appelant
     * @throws IOException si la source ne peut pas être lue
     */
    InputStream open() throws IOException;

    /**
     * Rend la taille annoncée.
     *
     * @return la taille annoncée, en octets
     */
    long size();
}
