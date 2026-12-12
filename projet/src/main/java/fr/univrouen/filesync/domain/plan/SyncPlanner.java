package fr.univrouen.filesync.domain.plan;

import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.change.ChangeDetector;
import fr.univrouen.filesync.domain.change.FileStatus;
import fr.univrouen.filesync.domain.change.StatusClassifier;
import fr.univrouen.filesync.domain.filter.PathSpecification;
import fr.univrouen.filesync.domain.rule.Decision;
import fr.univrouen.filesync.domain.rule.Situation;
import fr.univrouen.filesync.domain.rule.SyncRule;
import fr.univrouen.filesync.domain.rule.SyncRuleChain;
import fr.univrouen.filesync.domain.state.Registry;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;
import fr.univrouen.filesync.domain.tree.FileEntry;
import fr.univrouen.filesync.domain.tree.FileNode;
import fr.univrouen.filesync.domain.tree.Snapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Construit le plan de synchronisation d'un profil, sans rien écrire : fusion à trois voies entre
 * l'instantané de A, celui de B et le registre.
 *
 * <ol>
 *   <li>Chaque chemin de A ∪ B ∪ registre, hors exclusions, reçoit un symbole par côté.</li>
 *   <li>La chaîne de règles transforme chaque couple de symboles en actions. Sous un conflit
 *       fichier/dossier, aucun chemin n'est traité.</li>
 *   <li>Les dossiers sont réconciliés avec leur contenu : un dossier n'est supprimé que si rien
 *       ne reste dessous, et toute copie trouve ses dossiers parents de l'autre côté.</li>
 * </ol>
 */
public final class SyncPlanner {

    private final SyncRule rules;
    private final StatusClassifier classifier;
    private final ChangeDetector betweenSides;
    private final PathSpecification excluded;

    /**
     * Crée un planificateur.
     *
     * @param rules     la chaîne de décision
     * @param detectorA la comparaison des dates du côté A
     * @param detectorB la comparaison des dates du côté B
     * @param excluded  les chemins exclus de la synchronisation, avec leur contenu
     */
    public SyncPlanner(SyncRule rules, ChangeDetector detectorA, ChangeDetector detectorB,
                       PathSpecification excluded) {
        this.rules = Objects.requireNonNull(rules, "rules");
        this.classifier = new StatusClassifier(detectorA, detectorB);
        this.betweenSides = detectorA.or(detectorB);
        this.excluded = Objects.requireNonNull(excluded, "excluded");
    }

    /**
     * Crée le planificateur des règles du sujet.
     *
     * @param detectorA la comparaison des dates du côté A
     * @param detectorB la comparaison des dates du côté B
     * @param excluded  les chemins exclus
     * @return un planificateur avec la chaîne standard
     */
    public static SyncPlanner standard(ChangeDetector detectorA, ChangeDetector detectorB,
                                       PathSpecification excluded) {
        return new SyncPlanner(SyncRuleChain.standard(), detectorA, detectorB, excluded);
    }

    /**
     * Établit le plan complet, avant toute écriture.
     *
     * @param sideA    l'instantané du côté A
     * @param sideB    l'instantané du côté B
     * @param registry le registre du dernier sync
     * @return le plan ordonné
     * @throws IllegalStateException si aucune règle ne s'applique à un chemin
     */
    public SyncPlan plan(Snapshot sideA, Snapshot sideB, Registry registry) {
        SortedSet<RelativePath> paths = new TreeSet<>(sideA.paths());
        paths.addAll(sideB.paths());
        paths.addAll(registry.paths());

        List<SyncAction> actions = new ArrayList<>();
        List<RelativePath> blocked = new ArrayList<>();
        for (RelativePath path : paths) {
            if (excluded.isSatisfiedBy(path) || isUnderAny(path, blocked)) {
                continue;
            }
            Situation situation = situation(path, sideA, sideB, registry);
            if (situation.typeMismatch()) {
                blocked.add(path);
            }
            Decision decision = rules.decide(situation)
                    .orElseThrow(() -> new IllegalStateException("Aucune règle ne s'applique à " + situation));
            actions.addAll(decision.actions());
        }
        reconcileDirectories(actions, Side.A, sideA);
        reconcileDirectories(actions, Side.B, sideB);
        return SyncPlan.of(actions);
    }

    private Situation situation(RelativePath path, Snapshot sideA, Snapshot sideB, Registry registry) {
        Optional<FileNode> nodeA = sideA.node(path);
        Optional<FileNode> nodeB = sideB.node(path);
        Optional<RegistryEntry> recorded = registry.entry(path);
        FileStatus statusA = classifier.classify(Side.A, nodeA, recorded);
        FileStatus statusB = classifier.classify(Side.B, nodeB, recorded);
        return new Situation(path, nodeA, nodeB, recorded, statusA, statusB, sameDates(nodeA, nodeB));
    }

    private boolean sameDates(Optional<FileNode> nodeA, Optional<FileNode> nodeB) {
        if (nodeA.orElse(null) instanceof FileEntry fileA && nodeB.orElse(null) instanceof FileEntry fileB) {
            return betweenSides.sameDate(fileA.metadata().lastModified(), fileB.metadata().lastModified());
        }
        return nodeA.isPresent() && nodeB.isPresent();
    }

    private static boolean isUnderAny(RelativePath path, List<RelativePath> roots) {
        for (RelativePath root : roots) {
            if (root.isAncestorOf(path)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ajuste les actions sur les dossiers d'un côté. Une suppression de dossier est retirée si un
     * élément doit rester dessous (fichier modifié, copie reçue, chemin exclu) ; chaque élément
     * copié ou créé de ce côté reçoit les dossiers parents qui lui manquent.
     */
    private static void reconcileDirectories(List<SyncAction> actions, Side side, Snapshot current) {
        Set<RelativePath> remaining = new TreeSet<>(current.paths());
        for (SyncAction action : actions) {
            if (arrivesOn(action, side)) {
                remaining.add(action.path());
            } else if (leaves(action, side)) {
                remaining.remove(action.path());
            }
        }

        List<DeleteDirectory> deletions = new ArrayList<>();
        for (SyncAction action : actions) {
            if (action instanceof DeleteDirectory deletion && deletion.side() == side) {
                deletions.add(deletion);
            }
        }
        deletions.sort(Comparator.comparing(DeleteDirectory::path).reversed());
        for (DeleteDirectory deletion : deletions) {
            if (remaining.stream().anyMatch(deletion.path()::isAncestorOf)) {
                actions.remove(deletion);
                remaining.add(deletion.path());
            }
        }

        List<RelativePath> arrivals = new ArrayList<>();
        for (SyncAction action : actions) {
            if (arrivesOn(action, side)) {
                arrivals.add(action.path());
            }
        }
        for (RelativePath arrival : arrivals) {
            for (RelativePath parent = arrival.parent().orElseThrow(); !parent.isRoot();
                 parent = parent.parent().orElseThrow()) {
                if (remaining.add(parent)) {
                    actions.add(new CreateDirectory(parent, side));
                }
            }
        }
    }

    private static boolean arrivesOn(SyncAction action, Side side) {
        return switch (action) {
            case CopyFile copy -> copy.target() == side;
            case CreateDirectory create -> create.side() == side;
            default -> false;
        };
    }

    private static boolean leaves(SyncAction action, Side side) {
        return switch (action) {
            case DeleteFile delete -> delete.side() == side;
            case DeleteDirectory delete -> delete.side() == side;
            default -> false;
        };
    }
}
