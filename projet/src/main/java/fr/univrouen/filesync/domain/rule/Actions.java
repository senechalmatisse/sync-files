package fr.univrouen.filesync.domain.rule;

import fr.univrouen.filesync.domain.action.Conflict;
import fr.univrouen.filesync.domain.action.CopyFile;
import fr.univrouen.filesync.domain.action.CreateDirectory;
import fr.univrouen.filesync.domain.action.DeleteDirectory;
import fr.univrouen.filesync.domain.action.DeleteFile;
import fr.univrouen.filesync.domain.action.ForgetEntry;
import fr.univrouen.filesync.domain.action.RecordEntry;
import fr.univrouen.filesync.domain.action.SyncAction;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.Side;

/**
 * Traduit une décision de la table en action, selon que le chemin est un fichier ou un dossier.
 */
final class Actions {

    private Actions() {
    }

    /** Copier depuis un côté : un dossier se crée de l'autre côté, un fichier s'y copie. */
    static SyncAction copy(Situation situation, Side from) {
        return situation.isDirectory()
                ? new CreateDirectory(situation.path(), from.other())
                : new CopyFile(situation.path(), from, situation.metadata(from));
    }

    /** Supprimer d'un côté, puis oublier le chemin. */
    static SyncAction delete(Situation situation, Side on) {
        return situation.isDirectory()
                ? new DeleteDirectory(situation.path(), on)
                : new DeleteFile(situation.path(), on);
    }

    /** Enregistrer sans copier : le chemin est déjà identique des deux côtés. */
    static SyncAction record(Situation situation) {
        RegistryEntry entry = situation.isDirectory()
                ? RegistryEntry.directory(situation.path())
                : RegistryEntry.file(situation.path(),
                        situation.metadata(Side.A).lastModified(), situation.metadata(Side.B).lastModified());
        return new RecordEntry(entry);
    }

    /** Oublier un chemin disparu des deux côtés. */
    static SyncAction forget(Situation situation) {
        return new ForgetEntry(situation.path());
    }

    /** Poser un conflit, résolu plus tard par une stratégie. */
    static SyncAction conflict(Situation situation, Conflict.Reason reason) {
        return new Conflict(situation.path(), reason, situation.nodeA(), situation.nodeB());
    }
}
