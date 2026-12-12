package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.Side;

import java.io.Serial;

/**
 * Sync refusé par le garde-fou : un côté est vide alors que le registre ne l'est pas. Un disque
 * non monté ou un dossier vidé par erreur ferait sinon supprimer tous les fichiers de l'autre côté.
 */
public final class UnsafeSyncException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Crée l'exception du garde-fou.
     *
     * @param side     le côté vide
     * @param location son emplacement
     * @param entries  le nombre d'entrées du registre
     */
    public UnsafeSyncException(Side side, SideLocation location, int entries) {
        super("Le côté " + side + " (" + location + ") est vide alors que le registre compte " + entries
                + " entrée(s) : un disque non monté ou un dossier vidé ferait supprimer ces fichiers de l'autre côté. "
                + "Rien n'a été modifié ; relancez avec --force si ce côté doit vraiment être vidé.");
    }
}
