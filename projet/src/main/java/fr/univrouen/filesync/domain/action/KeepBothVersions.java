package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.Replicas;
import fr.univrouen.filesync.domain.state.FileMetadata;
import fr.univrouen.filesync.domain.state.RegistryChange;
import fr.univrouen.filesync.domain.state.RegistryEntry;
import fr.univrouen.filesync.domain.state.RelativePath;
import fr.univrouen.filesync.domain.state.Side;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Résout un conflit en gardant les deux versions (macro-commande) : la version écartée est d'abord
 * copiée des deux côtés sous un autre nom, puis la version gardée remplace l'autre sous le nom
 * d'origine. Les étapes s'arrêtent à la première erreur, si bien qu'aucune version n'est jamais
 * écrasée avant d'avoir été mise à l'abri.
 *
 * @param path        le fichier en conflit
 * @param kept        le côté dont la version garde le nom d'origine
 * @param copyPath    le nom de la version écartée, dans le même dossier
 * @param keptFile    taille et date de la version gardée
 * @param setAsideFile taille et date de la version écartée
 */
public record KeepBothVersions(RelativePath path, Side kept, RelativePath copyPath, FileMetadata keptFile,
                               FileMetadata setAsideFile) implements SyncAction {

    /** Vérifie les composants. */
    public KeepBothVersions {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(kept, "kept");
        Objects.requireNonNull(copyPath, "copyPath");
        Objects.requireNonNull(keptFile, "keptFile");
        Objects.requireNonNull(setAsideFile, "setAsideFile");
        if (copyPath.equals(path) || !copyPath.parent().equals(path.parent())) {
            throw new IllegalArgumentException("La copie de " + path + " doit avoir un autre nom, dans le même dossier : "
                    + copyPath);
        }
    }

    /**
     * Rend le côté dont la version est mise à l'abri.
     *
     * @return le côté dont la version est mise à l'abri sous {@link #copyPath}
     */
    public Side setAside() {
        return kept.other();
    }

    @Override
    public ActionResult execute(Replicas replicas) {
        Side aside = setAside();
        try {
            StoredContent asideContent = new StoredContent(replicas.store(aside), path, setAsideFile.size());
            Instant asideDate = setAsideFile.lastModified();
            Instant copyOnAside = replicas.store(aside).write(copyPath, asideContent, asideDate);
            Instant copyOnKept = replicas.store(kept).write(copyPath, asideContent, asideDate);

            StoredContent keptContent = new StoredContent(replicas.store(kept), path, keptFile.size());
            Instant keptDate = keptFile.lastModified();
            Instant replaced = replicas.store(aside).write(path, keptContent, keptDate);

            return new ActionResult.Success(this, new RegistryChange.Batch(List.of(
                    new RegistryChange.Put(entry(path, kept, keptDate, replaced)),
                    new RegistryChange.Put(entry(copyPath, kept, copyOnKept, copyOnAside)))));
        } catch (IOException | UncheckedIOException e) {
            return new ActionResult.Failure(this, Failures.describe(e));
        }
    }

    /** Entrée d'un fichier présent des deux côtés, d'après la date de chaque côté. */
    private static RegistryEntry entry(RelativePath file, Side side, Instant onSide, Instant onOther) {
        return side == Side.A ? RegistryEntry.file(file, onSide, onOther) : RegistryEntry.file(file, onOther, onSide);
    }
}
