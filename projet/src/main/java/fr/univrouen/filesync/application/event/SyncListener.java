package fr.univrouen.filesync.application.event;

/**
 * Écouteur des événements d'un sync.
 */
@FunctionalInterface
public interface SyncListener {

    /**
     * Reçoit un événement de la synchronisation.
     *
     * @param event l'événement, dans l'ordre où il se produit
     */
    void on(SyncEvent event);
}
