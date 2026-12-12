package fr.univrouen.filesync.application.store;

import fr.univrouen.filesync.domain.port.TransientStoreException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.Objects;

/**
 * Règle de reprise des opérations sur un côté : jusqu'à {@code maxAttempts} tentatives, séparées
 * par une pause qui double à chaque fois. Seule une {@link TransientStoreException} est reprise ;
 * toute autre erreur est rendue tout de suite.
 *
 * <p>La règle standard fait 3 tentatives, avec 1 s puis 2 s de pause : une coupure de quelques
 * secondes ne fait pas échouer la synchronisation, un serveur arrêté l'arrête en 3 s.</p>
 *
 * @param maxAttempts le nombre maximal de tentatives, au moins 1
 * @param firstPause  la pause avant la deuxième tentative
 * @param sleeper     la façon d'attendre, remplaçable dans les tests
 */
public record RetryPolicy(int maxAttempts, Duration firstPause, Sleeper sleeper) {

    /** Aucune reprise : une seule tentative. */
    public static final RetryPolicy NONE = new RetryPolicy(1, Duration.ZERO, _ -> { });

    /** Attente entre deux tentatives. */
    @FunctionalInterface
    public interface Sleeper {

        /**
         * Attend avant la tentative suivante.
         *
         * @param pause la durée d'attente
         * @throws InterruptedException si le fil est interrompu pendant l'attente
         */
        void sleep(Duration pause) throws InterruptedException;
    }

    /**
     * Une tentative d'opération.
     *
     * @param <T> le résultat de l'opération
     */
    @FunctionalInterface
    public interface Attempt<T> {

        /**
         * Tente l'opération.
         *
         * @return le résultat
         * @throws IOException si l'opération échoue
         */
        T run() throws IOException;
    }

    /** Prévenu avant chaque reprise, pour l'affichage. */
    @FunctionalInterface
    public interface RetryObserver {

        /**
         * Signale la reprise prochaine d'une opération.
         *
         * @param attempt     le numéro de la tentative à venir, à partir de 2
         * @param maxAttempts le nombre maximal de tentatives
         * @param pause       la pause qui précède cette tentative
         * @param cause       l'échec passager de la tentative précédente
         */
        void retrying(int attempt, int maxAttempts, Duration pause, TransientStoreException cause);
    }

    /**
     * Vérifie les composants.
     *
     * @throws IllegalArgumentException si {@code maxAttempts} est inférieur à 1 ou la pause négative
     */
    public RetryPolicy {
        Objects.requireNonNull(firstPause, "firstPause");
        Objects.requireNonNull(sleeper, "sleeper");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("Au moins une tentative : " + maxAttempts);
        }
        if (firstPause.isNegative()) {
            throw new IllegalArgumentException("Pause négative : " + firstPause);
        }
    }

    /**
     * Rend la règle standard.
     *
     * @return 3 tentatives, avec 1 s puis 2 s de pause
     */
    public static RetryPolicy standard() {
        return new RetryPolicy(3, Duration.ofSeconds(1), Thread::sleep);
    }

    /**
     * Exécute une opération, en la reprenant tant qu'elle échoue pour une raison passagère et qu'il
     * reste des tentatives.
     *
     * @param attempt  l'opération
     * @param observer prévenu avant chaque reprise
     * @param <T>      le résultat de l'opération
     * @return le résultat de la première tentative réussie
     * @throws TransientStoreException l'échec de la dernière tentative, si toutes ont échoué
     * @throws InterruptedIOException  si le fil est interrompu pendant une pause
     * @throws IOException             l'échec définitif d'une tentative
     */
    public <T> T run(Attempt<T> attempt, RetryObserver observer) throws IOException {
        Objects.requireNonNull(attempt, "attempt");
        Objects.requireNonNull(observer, "observer");
        Duration pause = firstPause;
        for (int number = 1; ; number++) {
            try {
                return attempt.run();
            } catch (TransientStoreException e) {
                if (number >= maxAttempts) {
                    throw e;
                }
                observer.retrying(number + 1, maxAttempts, pause, e);
                pauseFor(pause, e);
                pause = pause.multipliedBy(2);
            }
        }
    }

    private void pauseFor(Duration pause, TransientStoreException cause) throws InterruptedIOException {
        try {
            sleeper.sleep(pause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            InterruptedIOException interrupted = new InterruptedIOException("Reprise interrompue");
            interrupted.initCause(cause);
            throw interrupted;
        }
    }
}
