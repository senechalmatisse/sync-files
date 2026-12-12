package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RelativePath;

/**
 * Action d'un plan de synchronisation : décidée sans effet de bord, exécutée plus tard
 * sur les deux côtés. L'interface est scellée : un {@code switch} sur une action est exhaustif.
 */
public sealed interface SyncAction
        permits CopyFile, DeleteFile, CreateDirectory, DeleteDirectory, RecordEntry, ForgetEntry, Conflict,
                KeepBothVersions {

    /**
     * Rend le chemin concerné.
     *
     * @return le chemin concerné
     */
    RelativePath path();

    /**
     * Exécute l'action. Une erreur d'entrée-sortie ne lève pas d'exception : elle devient un
     * {@link ActionResult.Failure}, et les autres actions du plan continuent.
     *
     * @param replicas les deux côtés
     * @return le résultat, avec l'effet sur le registre en cas de succès
     */
    ActionResult execute(Replicas replicas);
}
