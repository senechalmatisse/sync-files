package fr.univrouen.filesync.domain.change;

/**
 * État d'un côté pour un chemin.
 */
public enum FileStatus {

    /** {@code +} : nouveau, ou date différente de celle du registre. */
    CHANGED("+"),

    /** {@code =} : date égale à celle du registre pour ce côté. */
    UNCHANGED("="),

    /** {@code ⊥} : absent de ce côté. */
    ABSENT("⊥");

    private final String symbol;

    FileStatus(String symbol) {
        this.symbol = symbol;
    }

    /**
     * Rend le symbole du sujet.
     *
     * @return le symbole du sujet : {@code +}, {@code =} ou {@code ⊥}
     */
    public String symbol() {
        return symbol;
    }
}
