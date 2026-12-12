package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.application.conflict.ConflictResolutionStrategy;
import fr.univrouen.filesync.application.conflict.ConflictStrategies;
import fr.univrouen.filesync.application.conflict.KeepBoth;
import fr.univrouen.filesync.application.conflict.SkipConflicts;
import fr.univrouen.filesync.application.event.SyncEvent;
import fr.univrouen.filesync.application.event.SyncListener;
import fr.univrouen.filesync.application.event.SyncReport;
import fr.univrouen.filesync.application.event.SyncSummary;
import fr.univrouen.filesync.application.execution.PlanExecutor;
import fr.univrouen.filesync.application.store.BackupFileStore;
import fr.univrouen.filesync.application.store.DryRunFileStore;
import fr.univrouen.filesync.application.store.LoggingFileStore;
import fr.univrouen.filesync.application.store.RetryPolicy;
import fr.univrouen.filesync.application.store.RetryingFileStore;
import fr.univrouen.filesync.domain.filter.GlobSpecification;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.plan.SyncPlan;
import fr.univrouen.filesync.domain.plan.SyncPlanner;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.port.ProfileRepository;
import fr.univrouen.filesync.domain.port.ReplicaFactories;
import fr.univrouen.filesync.domain.port.ReplicaFactory;
import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.profile.ConflictPolicy;
import fr.univrouen.filesync.domain.profile.Profile;
import fr.univrouen.filesync.domain.profile.ProfileName;
import fr.univrouen.filesync.domain.profile.SideLocation;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.DirectoryEntry;
import fr.univrouen.filesync.domain.tree.Snapshot;
import fr.univrouen.filesync.domain.tree.StatisticsVisitor;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Synchronise les deux côtés d'un profil (programme {@code sync}), en sept étapes : lire
 * {@code p.sync}, ouvrir les côtés, les parcourir, planifier, résoudre les conflits avant toute
 * écriture, exécuter, puis enregistrer le registre une seule fois.
 *
 * <p>Garde-fou : un côté vide alors que le registre ne l'est pas fait refuser le sync, sauf avec
 * l'option {@code force} ; une simulation n'est jamais refusée, puisqu'elle ne modifie rien.</p>
 *
 * <p>Chaque côté est repris selon une {@link RetryPolicy} dès son ouverture : un échec passager
 * (réseau, serveur momentanément indisponible) de l'ouverture, du parcours ou d'une action est
 * recommencé avant d'être compté comme un échec.</p>
 */
public final class Synchronize {

    /** Chemins jamais synchronisés : le dossier des sauvegardes, à la racine de chaque côté. */
    private static final PathSpecification RESERVED = GlobSpecification.of(List.of("/" + BackupFileStore.FOLDER));

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss'Z'").withZone(ZoneOffset.UTC);

    private final ProfileRepository profiles;
    private final ReplicaFactories factories;
    private final ConflictResolutionStrategy ask;
    private final SyncListener listener;
    private final Clock clock;
    private final RetryPolicy retryPolicy;

    /**
     * Crée le cas d'usage.
     *
     * @param profiles  le dépôt des profils
     * @param factories les types de côtés connus
     * @param ask       la stratégie qui demande à l'utilisateur (politique {@code ask})
     * @param listener  l'écouteur de la progression, par exemple l'affichage
     * @param clock     l'horloge : date du sync et des sauvegardes
     * @param retryPolicy la reprise des opérations qui échouent pour une raison passagère
     */
    public Synchronize(ProfileRepository profiles, ReplicaFactories factories, ConflictResolutionStrategy ask,
                       SyncListener listener, Clock clock, RetryPolicy retryPolicy) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.factories = Objects.requireNonNull(factories, "factories");
        this.ask = Objects.requireNonNull(ask, "ask");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
    }

    /**
     * Synchronise les deux côtés d'un profil, puis enregistre son registre.
     *
     * @param name    le profil
     * @param options les options de ce sync
     * @return le bilan, qui décide du code retour
     * @throws ProfileNotFoundException si aucun profil ne porte ce nom
     * @throws UnsafeSyncException      si le garde-fou refuse le sync : rien n'est modifié
     * @throws IOException              si un côté ne peut pas être ouvert ou parcouru, ou si le
     *                                  registre ne peut pas être enregistré
     */
    public SyncSummary execute(ProfileName name, SyncOptions options) throws IOException {
        Profile profile = profiles.find(name).orElseThrow(() -> new ProfileNotFoundException(name));
        Instant now = clock.instant();
        ReplicaFactory factoryA = factories.factoryFor(profile.sideA());
        ReplicaFactory factoryB = factories.factoryFor(profile.sideB());
        FileStore storeA = open(factoryA, Side.A, profile.sideA());
        FileStore storeB = open(factoryB, Side.B, profile.sideB());
        PathSpecification excluded = profile.settings().excluded().or(RESERVED);
        DirectoryEntry treeA = storeA.scan(excluded);
        DirectoryEntry treeB = storeB.scan(excluded);
        Snapshot sideA = Snapshot.of(treeA);
        Snapshot sideB = Snapshot.of(treeB);
        if (!options.dryRun() && !options.force()) {
            refuseIfOneSideIsEmpty(profile, sideA, sideB);
        }

        SyncPlan plan = SyncPlanner.standard(factoryA.changeDetector(), factoryB.changeDetector(), excluded)
                .plan(sideA, sideB, profile.registry());
        SyncReport report = new SyncReport(options.dryRun());
        PlanExecutor executor = new PlanExecutor(List.of(report, listener));
        Replicas replicas = new Replicas(wrap(storeA, Side.A, sideA, options, now, executor),
                wrap(storeB, Side.B, sideB, options, now, executor));

        executor.publish(new SyncEvent.Started(profile.name(), profile.sideA(), profile.sideB(), options.dryRun(),
                treeA.accept(StatisticsVisitor.INSTANCE), treeB.accept(StatisticsVisitor.INSTANCE)));
        PlanExecutor.Execution execution = executor.execute(plan, replicas, profile.registry(),
                strategy(profile, options, excluded, sideA, sideB, now), now);
        if (!options.dryRun()) {
            profiles.save(profile.withRegistry(execution.registry()));
        }
        SyncSummary summary = report.summary();
        executor.publish(new SyncEvent.Finished(summary));
        return summary;
    }

    /**
     * Ouvre un côté, en reprenant l'ouverture si elle échoue pour une raison passagère, puis
     * enveloppe le côté dans la reprise de ses opérations.
     */
    private FileStore open(ReplicaFactory factory, Side side, SideLocation location) throws IOException {
        FileStore store = retryPolicy.run(() -> factory.openStore(location),
                (attempt, maxAttempts, pause, cause) -> listener.on(new SyncEvent.Retrying(side,
                        SyncEvent.StoreAccess.Operation.OPEN, RelativePath.ROOT, attempt, maxAttempts, pause,
                        RetryingFileStore.reason(cause))));
        return new RetryingFileStore(store, side, retryPolicy, listener);
    }

    private static void refuseIfOneSideIsEmpty(Profile profile, Snapshot sideA, Snapshot sideB) {
        if (profile.registry().isEmpty()) {
            return;
        }
        for (Side side : Side.values()) {
            if ((side == Side.A ? sideA : sideB).isEmpty()) {
                throw new UnsafeSyncException(side, profile.side(side), profile.registry().size());
            }
        }
    }

    /** Enveloppes d'un côté : sauvegarde, puis simulation, puis journal publié au bilan et à l'écouteur. */
    private FileStore wrap(FileStore store, Side side, Snapshot before, SyncOptions options, Instant now,
                           PlanExecutor executor) {
        FileStore wrapped = store;
        if (options.backup() && !options.dryRun()) {
            wrapped = new BackupFileStore(wrapped, before, STAMP.format(now));
        }
        if (options.dryRun()) {
            wrapped = new DryRunFileStore(wrapped);
        }
        return new LoggingFileStore(wrapped, side, executor::publish);
    }

    private ConflictResolutionStrategy strategy(Profile profile, SyncOptions options, PathSpecification excluded,
                                                Snapshot sideA, Snapshot sideB, Instant now) {
        ConflictPolicy policy = options.conflictPolicy().orElse(profile.settings().conflictPolicy());
        if (options.dryRun() && policy == ConflictPolicy.ASK) {
            return SkipConflicts.INSTANCE;   // une simulation ne pose aucune question
        }
        Set<RelativePath> known = new HashSet<>(sideA.paths());
        known.addAll(sideB.paths());
        known.addAll(profile.registry().paths());
        return ConflictStrategies.forPolicy(policy, ask, () -> new KeepBoth(LocalDate.ofInstant(now, clock.getZone()),
                path -> known.contains(path) || excluded.isSatisfiedBy(path)));
    }
}
