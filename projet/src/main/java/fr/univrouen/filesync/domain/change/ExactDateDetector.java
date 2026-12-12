package fr.univrouen.filesync.domain.change;

import java.time.Instant;

/**
 * Compare les dates à la précision du système de fichiers local. Sans état : une seule instance.
 */
public enum ExactDateDetector implements ChangeDetector {

    /** L'unique instance. */
    INSTANCE;

    @Override
    public boolean sameDate(Instant current, Instant recorded) {
        return current.equals(recorded);
    }
}
