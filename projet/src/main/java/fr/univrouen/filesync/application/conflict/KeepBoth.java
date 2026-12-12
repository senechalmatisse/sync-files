package fr.univrouen.filesync.application.conflict;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Garde les deux versions (politique {@code keep-both}) : la plus récente garde le nom d'origine,
 * l'autre est copiée des deux côtés sous un nom qui dit d'où elle vient, par exemple
 * {@code notes (conflit B 2026-12-10).txt}. Un nom déjà pris reçoit un numéro :
 * {@code notes (conflit B 2026-12-10 2).txt}.
 *
 * <p>Une instance par sync : elle retient les noms qu'elle a déjà donnés.</p>
 */
public final class KeepBoth implements ConflictResolutionStrategy {

    /** Au-delà, le conflit reste sans réponse plutôt que de chercher un nom indéfiniment. */
    static final int MAX_ATTEMPTS = 1000;

    private final LocalDate date;
    private final Predicate<RelativePath> taken;
    private final Set<RelativePath> given = new HashSet<>();

    /**
     * Crée la stratégie qui garde les deux versions.
     *
     * @param date  date du sync, écrite dans le nom de la version écartée
     * @param taken {@code true} pour un nom à ne pas prendre : chemin présent d'un côté, au
     *              registre, ou exclu de la synchronisation (un fichier exclu n'est pas parcouru,
     *              il pourrait exister et serait écrasé)
     */
    public KeepBoth(LocalDate date, Predicate<RelativePath> taken) {
        this.date = Objects.requireNonNull(date, "date");
        this.taken = Objects.requireNonNull(taken, "taken");
    }

    @Override
    public Optional<SyncAction> resolve(Conflict conflict) {
        Optional<Side> newer = conflict.newerSide();
        if (newer.isEmpty()) {
            return Optional.empty();
        }
        Side kept = newer.get();
        Optional<RelativePath> copy = freeName(conflict.path(), kept.other());
        Optional<SyncAction> resolution = copy.flatMap(name -> conflict.keepBoth(kept, name));
        resolution.ifPresent(_ -> given.add(copy.get()));
        return resolution;
    }

    private Optional<RelativePath> freeName(RelativePath path, Side setAside) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            RelativePath candidate = copyName(path, setAside, date, attempt);
            if (!taken.test(candidate) && !given.contains(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * @param path     le fichier en conflit
     * @param setAside le côté de la version écartée
     * @param date     date du sync
     * @param attempt  1 pour le premier essai, puis 2, 3… si le nom est déjà pris
     * @return le nom de la version écartée, dans le même dossier
     */
    static RelativePath copyName(RelativePath path, Side setAside, LocalDate date, int attempt) {
        String name = path.name();
        int dot = name.lastIndexOf('.');
        boolean hasExtension = dot > 0;
        String base = hasExtension ? name.substring(0, dot) : name;
        String extension = hasExtension ? name.substring(dot) : "";
        String label = " (conflit " + setAside + " " + date + (attempt > 1 ? " " + attempt : "") + ")";
        return path.parent().orElse(RelativePath.ROOT).resolve(base + label + extension);
    }
}
