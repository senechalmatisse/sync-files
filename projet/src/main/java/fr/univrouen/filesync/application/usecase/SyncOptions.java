package fr.univrouen.filesync.application.usecase;

import fr.univrouen.filesync.domain.profile.ConflictPolicy;

import java.util.Objects;
import java.util.Optional;

/**
 * Options d'un sync.
 *
 * @param dryRun         simulation : le plan est calculé et affiché, rien n'est modifié
 * @param backup         sauvegarde de chaque fichier avant écrasement ou suppression
 * @param force          autorise un sync alors qu'un côté est vide et que le registre ne l'est pas
 * @param conflictPolicy politique de conflit pour ce sync, à la place de celle du profil
 */
public record SyncOptions(boolean dryRun, boolean backup, boolean force, Optional<ConflictPolicy> conflictPolicy) {

    /** Vérifie la politique. */
    public SyncOptions {
        Objects.requireNonNull(conflictPolicy, "conflictPolicy");
    }

    /**
     * Rend les options par défaut.
     *
     * @return les options par défaut : vrai sync, sans sauvegarde, garde-fou actif, politique du profil
     */
    public static SyncOptions defaults() {
        return new SyncOptions(false, false, false, Optional.empty());
    }
}
