package fr.univrouen.filesync.application.event;

/**
 * Écouteur qui ne fait rien (Null Object) : un sync lancé avec {@code --quiet} n'affiche ni
 * progression ni bilan, sans que le cas d'usage ait à tester une absence d'écouteur. Singleton sans
 * état, sous forme d'énumération.
 */
public enum SilentListener implements SyncListener {

    /** L'unique instance. */
    INSTANCE;

    @Override
    public void on(SyncEvent event) {
        // rien à afficher
    }
}
