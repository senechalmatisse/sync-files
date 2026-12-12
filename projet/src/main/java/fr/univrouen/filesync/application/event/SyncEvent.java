package fr.univrouen.filesync.application.event;

import fr.univrouen.filesync.domain.action.ActionResult;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.Statistics;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Ce qui se passe pendant un sync, dans l'ordre : {@link Started}, {@link PlanReady}, une
 * {@link ActionDone} par action, puis {@link Finished}. Chaque opération sur un côté publie en plus
 * un {@link StoreAccess}, que seul l'affichage détaillé montre ; s'y ajoutent, au besoin,
 * {@link Retrying} quand une opération est recommencée et {@link DateNotKept} quand un côté n'a pas
 * gardé la date d'un fichier écrit.
 */
public sealed interface SyncEvent {

    /**
     * Le sync commence : profil lu, côtés ouverts et parcourus.
     *
     * @param profile  le profil
     * @param sideA    l'emplacement du côté A
     * @param sideB    l'emplacement du côté B
     * @param dryRun   {@code true} pour une simulation, qui ne modifie rien
     * @param contentA ce que contient le côté A au départ, exclusions déduites
     * @param contentB ce que contient le côté B au départ
     */
    record Started(ProfileName profile, SideLocation sideA, SideLocation sideB, boolean dryRun,
                   Statistics contentA, Statistics contentB) implements SyncEvent {

        /** Vérifie les composants. */
        public Started {
            Objects.requireNonNull(profile, "profile");
            Objects.requireNonNull(sideA, "sideA");
            Objects.requireNonNull(sideB, "sideB");
            Objects.requireNonNull(contentA, "contentA");
            Objects.requireNonNull(contentB, "contentB");
        }
    }

    /**
     * Une opération sur un côté, publiée par le journal des côtés ({@code LoggingFileStore}).
     *
     * @param side      le côté
     * @param operation l'opération
     * @param path      le chemin concerné ; la racine pour un parcours
     */
    record StoreAccess(Side side, Operation operation, RelativePath path) implements SyncEvent {

        /** Opérations du port {@code FileStore}. */
        public enum Operation {
            /** Ouverture du côté : vérifie qu'il existe et, pour un serveur, s'y connecte. */
            OPEN,
            /** Parcours de l'arborescence. */
            SCAN,
            /** Lecture d'un fichier. */
            READ,
            /** Écriture d'un fichier, date comprise. */
            WRITE,
            /** Suppression d'un fichier ou d'un dossier vide. */
            DELETE,
            /** Création d'un dossier. */
            CREATE_DIRECTORY
        }

        /** Vérifie les composants. */
        public StoreAccess {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Une opération sur un côté a échoué pour une raison passagère (réseau, serveur indisponible) :
     * elle sera recommencée après une pause. Publié par {@code RetryingFileStore}.
     *
     * @param side        le côté
     * @param operation   l'opération recommencée
     * @param path        le chemin concerné ; la racine pour une ouverture ou un parcours
     * @param attempt     le numéro de la tentative à venir, à partir de 2
     * @param maxAttempts le nombre maximal de tentatives
     * @param pause       la pause avant cette tentative
     * @param reason      la cause de l'échec précédent
     */
    record Retrying(Side side, StoreAccess.Operation operation, RelativePath path, int attempt, int maxAttempts,
                    Duration pause, String reason) implements SyncEvent {

        /** Vérifie les composants. */
        public Retrying {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(pause, "pause");
            Objects.requireNonNull(reason, "reason");
            if (attempt < 2 || attempt > maxAttempts) {
                throw new IllegalArgumentException("Tentative " + attempt + " sur " + maxAttempts);
            }
        }
    }

    /**
     * Un fichier a été écrit, mais le côté ne lui a pas donné la date demandée, à la seconde près :
     * c'est le cas d'un serveur WebDAV qui ignore {@code X-OC-MTime} et date lui-même ce qu'il
     * reçoit. Le registre garde la date de chaque côté, la synchronisation suivante n'en est pas
     * perturbée ; seul l'utilisateur doit savoir que la date d'origine est perdue de ce côté.
     *
     * @param side      le côté écrit
     * @param path      le fichier
     * @param requested la date demandée, celle du fichier d'origine
     * @param obtained  la date que le côté a donnée au fichier
     */
    record DateNotKept(Side side, RelativePath path, Instant requested, Instant obtained) implements SyncEvent {

        /** Vérifie les composants. */
        public DateNotKept {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(requested, "requested");
            Objects.requireNonNull(obtained, "obtained");
        }
    }

    /**
     * Le plan est prêt et ses conflits ont reçu leur réponse ; rien n'est encore écrit.
     *
     * @param plan le plan qui va être exécuté
     */
    record PlanReady(SyncPlan plan) implements SyncEvent {

        /** Vérifie le plan. */
        public PlanReady {
            Objects.requireNonNull(plan, "plan");
        }
    }

    /**
     * Une action vient d'être exécutée.
     *
     * @param result son résultat
     */
    record ActionDone(ActionResult result) implements SyncEvent {

        /** Vérifie le résultat. */
        public ActionDone {
            Objects.requireNonNull(result, "result");
        }
    }

    /**
     * Le sync est terminé.
     *
     * @param summary son bilan
     */
    record Finished(SyncSummary summary) implements SyncEvent {

        /** Vérifie le bilan. */
        public Finished {
            Objects.requireNonNull(summary, "summary");
        }
    }
}
