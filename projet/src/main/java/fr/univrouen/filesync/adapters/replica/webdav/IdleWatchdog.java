package fr.univrouen.filesync.adapters.replica.webdav;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Surveillance d'un échange réseau : sans le moindre progrès (octet envoyé ou reçu, réponse
 * arrivée) pendant le délai d'inactivité, l'échange est abandonné. Contrairement au délai global de
 * {@code HttpRequest.timeout}, un gros transfert qui avance n'est jamais interrompu.
 *
 * <p>Les vérifications sont planifiées par {@link CompletableFuture#delayedExecutor} et s'exécutent
 * sur son fil de planification, partagé par la JVM : aucun fil à créer ni à arrêter. Elles sont
 * brèves (lire deux dates, au besoin annuler l'échange), et une seule est en attente par échange.</p>
 */
record IdleWatchdog(Duration idleTimeout) {

    /**
     * @param idleTimeout le délai d'inactivité, strictement positif
     */
    IdleWatchdog(Duration idleTimeout) {
        this.idleTimeout = Objects.requireNonNull(idleTimeout, "idleTimeout");
        if (idleTimeout.isZero() || idleTimeout.isNegative()) {
            throw new IllegalArgumentException("Délai d'inactivité non positif : " + idleTimeout);
        }
    }

    /**
     * @return le délai d'inactivité
     */
    @Override
    public Duration idleTimeout() {
        return idleTimeout;
    }

    /**
     * @return une nouvelle activité surveillée, sans action d'abandon pour l'instant
     */
    Activity start() {
        Activity activity = new Activity();
        activity.schedule(idleTimeout.toNanos());
        return activity;
    }

    /**
     * Un échange surveillé : il signale ses progrès, et se termine par {@link #close()}.
     */
    final class Activity implements AutoCloseable {

        private volatile long lastProgress = System.nanoTime();
        private volatile boolean finished;
        private volatile boolean expired;
        private Runnable abort = () -> {
        };

        private Activity() {
        }

        /**
         * Signale un progrès : le délai repart de zéro.
         */
        void progress() {
            lastProgress = System.nanoTime();
        }

        /**
         * @param action l'abandon de l'étape en cours de l'échange ; exécuté tout de suite si le
         *               délai est déjà dépassé
         */
        void abortWith(Runnable action) {
            Objects.requireNonNull(action, "action");
            boolean runNow;
            synchronized (this) {
                abort = action;
                runNow = expired;
            }
            if (runNow) {
                action.run();
            }
        }

        /**
         * @return {@code true} si l'échange a été abandonné faute de progrès
         */
        boolean expired() {
            return expired;
        }

        /**
         * Fin de l'échange : plus aucune vérification.
         */
        @Override
        public void close() {
            finished = true;
        }

        private void schedule(long delayNanos) {
            CompletableFuture.delayedExecutor(delayNanos, TimeUnit.NANOSECONDS, Runnable::run).execute(this::check);
        }

        private void check() {
            if (finished) {
                return;
            }
            long idle = System.nanoTime() - lastProgress;
            long limit = idleTimeout.toNanos();
            if (idle < limit) {
                schedule(limit - idle);
                return;
            }
            Runnable action;
            synchronized (this) {
                expired = true;
                action = abort;
            }
            action.run();
        }
    }
}
