package fr.univrouen.filesync.testsupport;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * Flux de sortie à relire, pour vérifier ce qu'une vue ou un contrôleur affiche.
 */
public final class Console {

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final PrintStream stream = new PrintStream(bytes, true, StandardCharsets.UTF_8);

    /** @return le flux à donner à la vue ou au contrôleur */
    public PrintStream stream() {
        return stream;
    }

    /** @return tout ce qui a été écrit, fins de ligne normalisées en {@code \n} */
    public String text() {
        stream.flush();
        return bytes.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    }
}
