package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.util.Objects;

/**
 * Enregistre un chemin déjà identique des deux côtés, sans rien copier : même fichier apparu des
 * deux côtés avec la même date, ou même dossier (ligne 6 de la table, dates égales).
 *
 * @param entry l'entrée à enregistrer
 */
public record RecordEntry(RegistryEntry entry) implements SyncAction {

    /** Vérifie l'entrée. */
    public RecordEntry {
        Objects.requireNonNull(entry, "entry");
    }

    @Override
    public RelativePath path() {
        return entry.path();
    }

    @Override
    public ActionResult execute(Replicas replicas) {
        return new ActionResult.Success(this, new RegistryChange.Put(entry));
    }
}
