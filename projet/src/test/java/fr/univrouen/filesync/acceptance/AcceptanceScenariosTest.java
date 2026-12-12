package fr.univrouen.filesync.acceptance;

import static fr.univrouen.filesync.acceptance.FileSyncCli.Input.CLOSED;
import static fr.univrouen.filesync.acceptance.FileSyncCli.Input.EMPTY_ANSWERS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.univrouen.filesync.acceptance.FileSyncCli.Result;
import fr.univrouen.filesync.testsupport.JsonParser;
import fr.univrouen.filesync.testsupport.KnownDefect;
import fr.univrouen.filesync.testsupport.WebDavTestServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Scénarios S1 à S13 du document de revue, joués de bout en bout sur les vrais programmes
 * {@code new-profile}, {@code sync} et {@code syncstat}, chacun lancé dans sa propre JVM
 * (voir {@link FileSyncCli}).
 *
 * <p>Un test par contrôle. Un contrôle qui échoue encore porte {@link KnownDefect} avec
 * l'identifiant du constat et le lot qui doit le corriger : il est rapporté comme ignoré tant que
 * l'anomalie existe, et fait échouer le build quand elle disparaît, pour que l'on retire
 * l'annotation.</p>
 *
 * <p>Les dates de base sont dans le passé et les dates de modification dans le futur : une
 * modification est donc toujours plus récente que le dernier sync, quel que soit le jour où
 * les tests tournent. S12 et S13 utilisent un {@link WebDavTestServer} lancé dans le test.</p>
 *
 * <p>Lancement : {@code ./mvnw test -Dgroups=acceptance}.</p>
 */
@Tag("acceptance")
@DisplayName("Scénarios d'acceptation S1 à S13")
class AcceptanceScenariosTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    /** Date d'origine des fichiers, avant le premier sync. */
    private static final Instant PAST = NOW.minus(400, ChronoUnit.DAYS);
    /** Date d'origine plus récente que {@link #PAST}, avant le premier sync. */
    private static final Instant LATER_PAST = PAST.plus(150, ChronoUnit.DAYS);
    /** Dates de modification, après tout sync. */
    private static final Instant FUTURE_1 = NOW.plus(20, ChronoUnit.DAYS);
    private static final Instant FUTURE_2 = FUTURE_1.plus(1, ChronoUnit.DAYS);
    private static final Instant FUTURE_3 = FUTURE_1.plus(2, ChronoUnit.DAYS);

    @TempDir
    Path racine;

    // S1 à S6 : table de décision

    @Test
    @DisplayName("S01 - premier sync : la version récente de B n'est pas perdue")
    void s01FirstSyncKeepsNewestVersion() throws Exception {
        FileSyncCli cli = prepare("S01");
        Path dir = cli.workDir();
        write(dir.resolve("A/notes.txt"), "version A (ancienne)", PAST);
        write(dir.resolve("B/notes.txt"), "version B (recente)", LATER_PAST);
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");

        cli.sync(EMPTY_ANSWERS, "p");

        assertTrue(contentPresent("version B (recente)", dir.resolve("A"), dir.resolve("B")),
                "la version récente de B a disparu de A et de B");
    }

    @Test
    @DisplayName("S02 - un sous-dossier et un dossier vide de A sont créés dans B")
    void s02SubdirectoriesArePropagated() throws Exception {
        FileSyncCli cli = prepare("S02");
        Path dir = cli.workDir();
        write(dir.resolve("A/docs/sub/x.txt"), "x", PAST);
        Files.createDirectories(dir.resolve("A/vide"));
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");

        cli.sync(EMPTY_ANSWERS, "p");

        assertTrue(Files.isRegularFile(dir.resolve("B/docs/sub/x.txt")), "B/docs/sub/x.txt n'a pas été créé");
        assertTrue(Files.isDirectory(dir.resolve("B/vide")), "le dossier vide B/vide n'a pas été créé");
    }

    @Test
    @DisplayName("S03 - vrai conflit : aucune des deux versions n'est perdue")
    void s03ConflictLosesNoVersion() throws Exception {
        FileSyncCli cli = prepare("S03");
        Path dir = cli.workDir();
        write(dir.resolve("A/f.txt"), "base", PAST);
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");
        succeeded(cli.sync(EMPTY_ANSWERS, "p"), "premier sync");
        write(dir.resolve("A/f.txt"), "modif A (importante)", FUTURE_1);
        write(dir.resolve("B/f.txt"), "modif B", FUTURE_2);

        cli.sync(EMPTY_ANSWERS, "p");

        Path a = dir.resolve("A");
        Path b = dir.resolve("B");
        assertTrue(contentPresent("modif A (importante)", a, b), "la modification faite dans A est perdue");
        assertTrue(contentPresent("modif B", a, b), "la modification faite dans B est perdue");
    }

    @Test
    @DisplayName("S04 - supprimé dans A puis modifié dans B : la modification n'est pas supprimée")
    void s04ModifiedFileIsNotDeleted() throws Exception {
        FileSyncCli cli = prepare("S04");
        Path dir = cli.workDir();
        write(dir.resolve("A/g.txt"), "base", PAST);
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");
        succeeded(cli.sync(EMPTY_ANSWERS, "p"), "premier sync");
        Files.delete(dir.resolve("A/g.txt"));
        write(dir.resolve("B/g.txt"), "modif importante dans B", FUTURE_1);

        cli.sync(EMPTY_ANSWERS, "p");

        assertTrue(contentPresent("modif importante dans B", dir.resolve("A"), dir.resolve("B")),
                "la modification faite dans B a été supprimée");
    }

    @Test
    @DisplayName("S05 - sans terminal, les fichiers sans conflit sont quand même synchronisés")
    void s05OtherFilesSyncedDespiteConflict() throws Exception {
        FileSyncCli cli = prepare("S05");
        runS05(cli);

        long propagated = 0;
        for (int i = 1; i <= 5; i++) {
            if (hasLine(cli.workDir().resolve("B/z" + i + ".txt"), "modif z")) {
                propagated++;
            }
        }
        assertEquals(5, propagated, "fichiers z1 à z5 modifiés dans A et propagés dans B");
    }

    @Test
    @DisplayName("S05 - code retour non nul quand un conflit reste non résolu")
    void s05UnresolvedConflictGivesNonZeroExitCode() throws Exception {
        FileSyncCli cli = prepare("S05");

        Result sync = runS05(cli);

        assertNotEquals(0, sync.exitCode(), "code retour 0 alors qu'un conflit reste non résolu");
    }

    @Test
    @DisplayName("S06 - une modification faite dans A seulement est propagée dans B")
    void s06OneSidedChangeIsPropagated() throws Exception {
        FileSyncCli cli = prepare("S06");
        runS06(cli);

        assertTrue(hasLine(cli.workDir().resolve("B/h.txt"), "modif A seulement"),
                "B/h.txt ne contient pas la modification faite dans A");
    }

    @Test
    @DisplayName("S06 - la copie porte la date de l'original")
    void s06CopyKeepsOriginalDate() throws Exception {
        FileSyncCli cli = prepare("S06");
        runS06(cli);

        Path original = cli.workDir().resolve("A/h.txt");
        Path copy = cli.workDir().resolve("B/h.txt");
        assertTrue(Files.isRegularFile(copy), "B/h.txt absent");
        assertEquals(millis(original), millis(copy), "dates de A/h.txt et de B/h.txt, en millisecondes");
    }

    // S7 à S11 : entrées et stockage

    @Test
    @DisplayName("S07 - code retour non nul pour un profil inexistant")
    void s07UnknownProfileGivesNonZeroExitCode() throws Exception {
        FileSyncCli cli = prepare("S07");

        Result sync = cli.sync(CLOSED, "profil_inexistant");

        assertNotEquals(0, sync.exitCode(), "code retour 0 pour un profil inexistant");
    }

    @Test
    @DisplayName("S07 - code retour non nul pour des arguments invalides")
    void s07InvalidArgumentsGiveNonZeroExitCode() throws Exception {
        FileSyncCli cli = prepare("S07");

        Result created = cli.newProfile("un_seul_argument");

        assertNotEquals(0, created.exitCode(), "code retour 0 pour des arguments invalides");
    }

    @Test
    @DisplayName("S07 - un profil vers des dossiers inexistants est refusé")
    void s07ProfileWithMissingFoldersIsRefused() throws Exception {
        FileSyncCli cli = prepare("S07");
        Path missing = cli.workDir().resolve("inexistant");

        Result created = cli.newProfile("p2", missing.resolve("A").toString(), missing.resolve("B").toString());
        Result stat = cli.syncStat("p2");

        assertNotEquals(0, created.exitCode(), "new-profile accepte des dossiers inexistants");
        assertNotEquals(0, stat.exitCode(), "syncstat affiche un profil qui n'aurait pas dû être créé");
    }

    @Test
    @DisplayName("S08 - un nom de profil qui sort du dossier d'état est refusé")
    void s08PathTraversalNameIsRefused() throws Exception {
        FileSyncCli cli = prepare("S08");

        Result created = cli.newProfile("../../evasion", "A", "B");

        assertNotEquals(0, created.exitCode(), "new-profile accepte le nom ../../evasion");
    }

    @Test
    @DisplayName("S08 - aucun fichier n'est écrit hors du dossier d'état")
    void s08NothingWrittenOutsideStateFolder() throws Exception {
        FileSyncCli cli = prepare("S08");

        cli.newProfile("../../evasion", "A", "B");

        try (Stream<Path> all = Files.walk(racine)) {
            assertTrue(all.noneMatch(p -> p.getFileName().toString().startsWith("evasion")),
                    "un fichier evasion* a été écrit hors du dossier d'état");
        }
    }

    @Test
    @DisplayName("S09 - une entité externe dans le registre n'est jamais résolue (XXE)")
    void s09ExternalEntityIsNeverResolved() throws Exception {
        FileSyncCli cli = prepare("S09");
        Path dir = cli.workDir();
        Path secret = write(racine.resolve("secret.txt"), "CONTENU-SECRET-LOCAL", PAST);
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");
        String entity = "<!ENTITY xxe SYSTEM \"" + secret.toUri() + "\">";
        writeXml(cli.stateDir().resolve("p.sync"),
                "<!DOCTYPE sync [ " + entity + " ]>",
                "<sync version=\"2\"><profile><name>p</name>",
                "<side id=\"A\">" + dir.resolve("A").toUri() + "</side>",
                "<side id=\"B\">" + dir.resolve("B").toUri() + "</side></profile>",
                "<registry><entry date-a=\"" + PAST + "\" date-b=\"" + PAST + "\">&xxe;</entry></registry></sync>");

        Result stat = cli.syncStat("p");

        assertFalse(stat.output().contains("CONTENU-SECRET-LOCAL"),
                "syncstat affiche le contenu d'un fichier local désigné par une entité externe");
    }

    @Test
    @DisplayName("S10 - syncstat affiche le profil et son registre")
    void s10SyncStatShowsProfileAndRegistry() throws Exception {
        FileSyncCli cli = prepare("S10");
        write(cli.workDir().resolve("A/a.txt"), "a", PAST);
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");
        succeeded(cli.sync(EMPTY_ANSWERS, "p"), "sync");

        Result stat = cli.syncStat("p");

        assertEquals(0, stat.exitCode(), "code retour de syncstat");
        assertTrue(stat.output().contains("a.txt"), "a.txt absent de la sortie de syncstat :\n" + stat.output());
    }

    @Test
    @DisplayName("S10 - syncstat --format json rend un JSON valide, utilisable par un script")
    void s10SyncStatWritesValidJson() throws Exception {
        FileSyncCli cli = prepare("S10");
        write(cli.workDir().resolve("A/notes du jour.txt"), "a", PAST);
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");
        succeeded(cli.sync(EMPTY_ANSWERS, "p"), "sync");

        Result stat = cli.filesync();

        assertEquals(0, stat.exitCode(), "code retour de filesync syncstat :\n" + stat.output());
        Map<String, Object> status = JsonParser.object(stat.standardOutput());
        assertEquals("p", status.get("profile"));
        assertEquals(List.of(Map.of("path", "notes du jour.txt", "type", "file",
                        "dateA", PAST.toString(), "dateB", PAST.toString())),
                status.get("entries"), stat.output());
    }

    @Test
    @DisplayName("S11 - recréer un profil vers d'autres dossiers ne supprime aucun fichier")
    void s11RecreatedProfileDeletesNothing() throws Exception {
        FileSyncCli cli = prepare("S11");
        Path dir = cli.workDir();
        write(dir.resolve("A1/f.txt"), "f v1", PAST);
        Files.createDirectories(dir.resolve("B1"));
        Files.createDirectories(dir.resolve("B2"));
        succeeded(cli.newProfile("p", "A1", "B1"), "new-profile vers A1 et B1");
        succeeded(cli.sync(EMPTY_ANSWERS, "p"), "premier sync");
        write(dir.resolve("A2/f.txt"), "precieux", PAST);

        cli.newProfile("p", "A2", "B2");   // refusé (EF-02) ou registre neuf : les deux issues conviennent
        cli.sync(EMPTY_ANSWERS, "p");

        assertTrue(contentPresent("precieux", dir.resolve("A2"), dir.resolve("B2")),
                "A2/f.txt a été supprimé par le registre de l'ancien profil");
    }

    // S12 et S13 : côté WebDAV

    @Test
    @Tag("webdav")
    @DisplayName("S12 - un fichier local est publié sur le serveur WebDAV")
    void s12LocalFileIsPublished() throws Exception {
        FileSyncCli cli = prepare("S12");
        try (WebDavTestServer server = WebDavTestServer.start(Files.createDirectories(racine.resolve("dav")), 0, false)) {
            Path collection = Files.createDirectories(server.root().resolve("s12"));
            write(cli.workDir().resolve("A/w.txt"), "publie depuis A", PAST);
            accepted(cli.newProfile("p", "A", server.baseUri().resolve("s12/").toString()), "new-profile avec un côté WebDAV");

            Result sync = accepted(cli.sync(EMPTY_ANSWERS, "p"), "sync vers WebDAV");

            Path published = collection.resolve("w.txt");
            assertTrue(Files.isRegularFile(published), "w.txt absent du serveur");
            assertEquals("publie depuis A", readText(published).strip(), "contenu de w.txt sur le serveur");
            assertTrue(sync.output().contains("1 fichier écrit n'a pas gardé sa date d'origine"),
                    "le bilan doit signaler que ce serveur, qui ignore X-OC-MTime, n'a pas gardé la date :\n"
                            + sync.output());
        }
    }

    @Test
    @Tag("webdav")
    @DisplayName("S13 - une modification faite sur le serveur est rapatriée dans A")
    void s13ServerChangeIsFetched() throws Exception {
        FileSyncCli cli = prepare("S13");
        try (WebDavTestServer server = WebDavTestServer.start(Files.createDirectories(racine.resolve("dav")), 0, false)) {
            runS13(cli, server);

            assertTrue(hasLine(cli.workDir().resolve("A/w.txt"), "modifie sur le serveur"),
                    "A/w.txt ne contient pas la modification faite sur le serveur");
        }
    }

    @Test
    @Tag("webdav")
    @DisplayName("S13 - la copie locale porte la date du serveur")
    void s13LocalCopyKeepsServerDate() throws Exception {
        FileSyncCli cli = prepare("S13");
        try (WebDavTestServer server = WebDavTestServer.start(Files.createDirectories(racine.resolve("dav")), 0, false)) {
            Path onServer = runS13(cli, server);

            assertEquals(seconds(onServer), seconds(cli.workDir().resolve("A/w.txt")),
                    "dates du fichier sur le serveur et de A/w.txt, en secondes (précision HTTP)");
        }
    }

    // étapes communes

    /** S5 : un conflit sur f.txt et cinq fichiers modifiés dans A seulement, sans terminal. */
    private static Result runS05(FileSyncCli cli) throws IOException, InterruptedException {
        Path dir = cli.workDir();
        write(dir.resolve("A/f.txt"), "base", PAST);
        for (int i = 1; i <= 5; i++) {
            write(dir.resolve("A/z" + i + ".txt"), "autre", PAST);
        }
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");
        succeeded(cli.sync(EMPTY_ANSWERS, "p"), "premier sync");
        write(dir.resolve("A/f.txt"), "modif A", FUTURE_1);
        write(dir.resolve("B/f.txt"), "modif B", FUTURE_2);
        for (int i = 1; i <= 5; i++) {
            write(dir.resolve("A/z" + i + ".txt"), "modif z", FUTURE_3);
        }
        return cli.sync(CLOSED, "p");
    }

    /** S6 : h.txt modifié dans A seulement après un premier sync. */
    private static void runS06(FileSyncCli cli) throws IOException, InterruptedException {
        Path dir = cli.workDir();
        write(dir.resolve("A/h.txt"), "base", PAST);
        succeeded(cli.newProfile("p", "A", "B"), "new-profile");
        succeeded(cli.sync(EMPTY_ANSWERS, "p"), "premier sync");
        write(dir.resolve("A/h.txt"), "modif A seulement", FUTURE_1);
        cli.sync(EMPTY_ANSWERS, "p");
    }

    /** S12 puis S13 : w.txt publié, modifié sur le serveur, puis sync ; rend le fichier du serveur. */
    private static Path runS13(FileSyncCli cli, WebDavTestServer server) throws IOException, InterruptedException {
        Path collection = Files.createDirectories(server.root().resolve("s13"));
        write(cli.workDir().resolve("A/w.txt"), "publie depuis A", PAST);
        accepted(cli.newProfile("p", "A", server.baseUri().resolve("s13/").toString()), "new-profile avec un côté WebDAV");
        accepted(cli.sync(EMPTY_ANSWERS, "p"), "premier sync vers WebDAV");
        Path onServer = write(collection.resolve("w.txt"), "modifie sur le serveur", FUTURE_1);
        cli.sync(EMPTY_ANSWERS, "p");
        return onServer;
    }

    // outils

    /** Crée le dossier du scénario avec A et B vides, comme le script fsynxte01.sh. */
    private FileSyncCli prepare(String scenario) throws IOException {
        FileSyncCli cli = new FileSyncCli(racine.resolve(scenario));
        Files.createDirectories(cli.workDir().resolve("A"));
        Files.createDirectories(cli.workDir().resolve("B"));
        return cli;
    }

    /** Une étape de préparation doit réussir ; sinon le test est en erreur, et non une anomalie connue. */
    private static Result succeeded(Result result, String step) {
        if (result.exitCode() != 0) {
            throw new IllegalStateException(step + " a échoué (code " + result.exitCode() + ") :\n" + result.output());
        }
        return result;
    }

    /**
     * Une étape qui relève de la fonction testée doit réussir ; sinon le test échoue comme une
     * assertion, et une anomalie connue reste reconnue. Exemple : créer un profil vers un côté
     * WebDAV fait partie de ce que S12 et S13 vérifient.
     */
    private static Result accepted(Result result, String step) {
        assertEquals(0, result.exitCode(), step + " a échoué :\n" + result.output());
        return result;
    }

    private static Path write(Path file, String content, Instant modified) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content + "\n", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(modified));
        return file;
    }

    private static void writeXml(Path file, String... lines) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, "<?xml version=\"1.0\"?>\n" + String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    }

    private static String readText(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Vrai si un fichier sous l'un des dossiers contient le texte, comme {@code grep -rF}. */
    private static boolean contentPresent(String text, Path... roots) throws IOException {
        for (Path root : roots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                if (files.filter(Files::isRegularFile).anyMatch(f -> readText(f).contains(text))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Vrai si le fichier existe et contient exactement cette ligne, comme {@code grep -x}. */
    private static boolean hasLine(Path file, String line) {
        return Files.isRegularFile(file) && readText(file).lines().anyMatch(line::equals);
    }

    private static long millis(Path file) throws IOException {
        return Files.getLastModifiedTime(file).toMillis();
    }

    private static long seconds(Path file) throws IOException {
        return Files.getLastModifiedTime(file).toInstant().getEpochSecond();
    }
}
