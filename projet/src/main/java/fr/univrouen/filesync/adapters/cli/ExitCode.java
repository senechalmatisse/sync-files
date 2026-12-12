package fr.univrouen.filesync.adapters.cli;

/**
 * Codes retour des trois programmes.
 */
public enum ExitCode {

    /** Tout s'est bien passé. */
    OK(0),
    /** Arguments, nom de profil ou emplacement invalides, profil inconnu ou déjà existant : rien n'est fait. */
    INVALID_INPUT(1),
    /** Échec d'entrée-sortie, garde-fou, ou au moins une action en échec. */
    FAILURE(2),
    /** Au moins un conflit reste sans réponse ; tout le reste est synchronisé. */
    UNRESOLVED_CONFLICTS(3);

    private final int code;

    ExitCode(int code) {
        this.code = code;
    }

    /**
     * Rend le code transmis au système.
     *
     * @return la valeur rendue au système
     */
    public int code() {
        return code;
    }
}
