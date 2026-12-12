package fr.univrouen.filesync.domain.tree;

/**
 * Visiteur concret qui compte fichiers, dossiers et octets d'une arborescence. Sans état, il
 * existe en un seul exemplaire.
 */
public enum StatisticsVisitor implements FileNodeVisitor<Statistics> {

    /** L'unique instance. */
    INSTANCE;

    @Override
    public Statistics visitFile(FileEntry file) {
        return new Statistics(1, 0, file.metadata().size());
    }

    @Override
    public Statistics visitDirectory(DirectoryEntry directory) {
        Statistics total = directory.path().isRoot() ? Statistics.ZERO : new Statistics(0, 1, 0);
        for (FileNode child : directory.children()) {
            total = total.plus(child.accept(this));
        }
        return total;
    }
}
