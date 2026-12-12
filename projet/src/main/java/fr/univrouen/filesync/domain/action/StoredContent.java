package fr.univrouen.filesync.domain.action;

import fr.univrouen.filesync.domain.port.FileContent;
import fr.univrouen.filesync.domain.port.FileStore;
import fr.univrouen.filesync.domain.state.RelativePath;

import java.io.IOException;
import java.io.InputStream;

/**
 * Contenu d'un fichier d'un côté, relu à chaque ouverture.
 *
 * @param source le côté d'origine
 * @param path   le fichier
 * @param size   sa taille au moment du parcours
 */
record StoredContent(FileStore source, RelativePath path, long size) implements FileContent {

    @Override
    public InputStream open() throws IOException {
        return source.read(path);
    }
}
