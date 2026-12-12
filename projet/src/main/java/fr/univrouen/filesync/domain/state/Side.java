package fr.univrouen.filesync.domain.state;

/**
 * Un des deux côtés synchronisés : le dossier A ou le dossier B du profil.
 */
public enum Side {

    /** Premier dossier du profil. */
    A,

    /** Second dossier du profil. */
    B;

    /**
     * Rend l'autre côté.
     *
     * @return l'autre côté
     */
    public Side other() {
        return this == A ? B : A;
    }
}
