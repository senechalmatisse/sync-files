package fr.univrouen.filesync.acceptance;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Lance les programmes de FileSync ({@code fr.univrouen.filesync.bootstrap}) comme un utilisateur :
 * chacun dans sa propre JVM, depuis un dossier de travail, avec une entrée standard choisie, et
 * rend son code retour et sa sortie.
 *
 * <p>La propriété système {@code filesync.classpath}, fixée par le {@code pom.xml}, désigne les
 * classes à lancer (par défaut, le classpath du test). La variable d'environnement
 * {@code FILESYNC_HOME} désigne le sous-dossier {@code etat} du dossier de travail, où les
 * programmes rangent {@code p.sync} (ENF-08).</p>
 */
final class FileSyncCli {

    /**
     * Ce que rend un programme.
     *
     * @param exitCode       son code retour
     * @param output         sa sortie standard, suivie de sa sortie d'erreur
     * @param standardOutput sa seule sortie standard, par exemple un document JSON
     */
    record Result(int exitCode, String output, String standardOutput) { }

    /** Entrée standard donnée au programme. */
    enum Input {
        /** Cinquante lignes vides : l'utilisateur appuie sur Entrée à chaque question. */
        EMPTY_ANSWERS,
        /** Entrée fermée d'emblée, comme {@code < /dev/null} : aucun terminal. */
        CLOSED
    }

    private static final long TIMEOUT_SECONDS = 120;

    private static final String MAIN_PACKAGE = "fr.univrouen.filesync.bootstrap";

    private final Path workDir;
    private final Path logDir;
    private final String classPath;
    private int launches;

    /**
     * @param workDir dossier courant des programmes ; il est créé au besoin
     */
    FileSyncCli(Path workDir) {
        this.workDir = workDir;
        this.logDir = workDir.resolveSibling(workDir.getFileName() + "-journal");
        this.classPath = System.getProperty("filesync.classpath", System.getProperty("java.class.path"));
    }

    /** @return le dossier courant des programmes */
    Path workDir() {
        return workDir;
    }

    /** @return le dossier désigné par {@code FILESYNC_HOME} */
    Path stateDir() {
        return workDir.resolve("etat");
    }

    Result newProfile(String... args) throws IOException, InterruptedException {
        return run("NewProfileApp", Input.CLOSED, args);
    }

    Result sync(Input input, String... args) throws IOException, InterruptedException {
        return run("SyncApp", input, args);
    }

    Result syncStat(String... args) throws IOException, InterruptedException {
        return run("SyncStatApp", Input.CLOSED, args);
    }

    Result filesync() throws IOException, InterruptedException {
        return run("FileSyncApp", Input.CLOSED, "syncstat", "--format", "json", "p");
    }

    private Result run(String program, Input input, String... args) throws IOException, InterruptedException {
        Files.createDirectories(workDir);
        Files.createDirectories(logDir);
        launches++;
        Path stdin = logDir.resolve(launches + "-" + program + ".entree");
        Path output = logDir.resolve(launches + "-" + program + ".log");
        Path errors = logDir.resolve(launches + "-" + program + ".err");
        Files.writeString(stdin, input == Input.EMPTY_ANSWERS ? "\n".repeat(50) : "", StandardCharsets.UTF_8);

        String mainClass = MAIN_PACKAGE + "." + program;
        requireOnClassPath(mainClass);
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Dstdout.encoding=UTF-8");
        command.add("-Dstderr.encoding=UTF-8");
        command.add("-cp");
        command.add(classPath);
        command.add(mainClass);
        command.addAll(List.of(args));

        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectInput(stdin.toFile())
                .redirectOutput(output.toFile())
                .redirectError(errors.toFile());
        builder.environment().put("FILESYNC_HOME", stateDir().toString());

        Process process = builder.start();
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor();
            throw new IllegalStateException(program + " " + String.join(" ", args)
                    + " ne s'est pas terminé en " + TIMEOUT_SECONDS + " s (journal : " + output + ")");
        }
        String standardOutput = Files.readString(output, StandardCharsets.UTF_8);
        String errorOutput = Files.readString(errors, StandardCharsets.UTF_8);
        return new Result(process.exitValue(), standardOutput + errorOutput, standardOutput);
    }

    /**
     * Refuse de lancer un programme absent : sans ce contrôle, l'échec « classe introuvable »
     * d'une JVM se lirait comme un code retour non nul voulu, et un test passerait à tort.
     * Les archives du classpath ne sont pas inspectées.
     */
    private void requireOnClassPath(String mainClass) {
        String classFile = mainClass.replace('.', '/') + ".class";
        for (String entry : classPath.split(File.pathSeparator)) {
            if (entry.isBlank()) {
                continue;
            }
            Path location = Path.of(entry);
            boolean archive = Files.isRegularFile(location);
            if (archive || Files.isRegularFile(location.resolve(classFile))) {
                return;
            }
        }
        throw new IllegalStateException("Programme " + mainClass + " introuvable dans " + classPath
                + " : vérifier filesync.classpath");
    }
}
