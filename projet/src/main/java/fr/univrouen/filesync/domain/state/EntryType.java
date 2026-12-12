package fr.univrouen.filesync.domain.state;

/**
 * Nature d'un élément synchronisé : seuls les fichiers réguliers et les dossiers sont pris en
 * compte, pas les liens symboliques.
 */
public enum EntryType {

    /** Fichier régulier. */
    FILE,

    /** Dossier. */
    DIRECTORY
}
