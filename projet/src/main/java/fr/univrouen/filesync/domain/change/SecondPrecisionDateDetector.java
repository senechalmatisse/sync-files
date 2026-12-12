package fr.univrouen.filesync.domain.change;

import java.time.Instant;

/**
 * Compare les dates à la seconde, comme les dates HTTP d'un serveur WebDAV. Sans état : une seule instance.
 */
public enum SecondPrecisionDateDetector implements ChangeDetector {

    /** L'unique instance. */
    INSTANCE;

    @Override
    public boolean sameDate(Instant current, Instant recorded) {
        return current.getEpochSecond() == recorded.getEpochSecond();
    }
}
