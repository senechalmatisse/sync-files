package fr.univrouen.filesync.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.GeneralCodingRules;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Règles d'architecture vérifiées sur les classes de production.
 *
 * <p>Toutes les dépendances pointent vers le domaine : le domaine ne
 * dépend que de lui-même, l'application que du domaine, et aucun des deux ne fait d'entrée-sortie.
 * Le routeur choisit le contrôleur, les contrôleurs passent par la
 * façade et confient l'affichage aux vues, et seule la racine de composition touche à la console et
 * au code retour.</p>
 */
@Tag("architecture")
@DisplayName("Règles d'architecture")
class ArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("fr.univrouen.filesync");

    private static final String DOMAIN = "fr.univrouen.filesync.domain..";
    private static final String APPLICATION = "fr.univrouen.filesync.application..";
    private static final String ADAPTERS = "fr.univrouen.filesync.adapters..";
    private static final String BOOTSTRAP = "fr.univrouen.filesync.bootstrap..";

    @Test
    @DisplayName("le domaine ne dépend d'aucune autre couche")
    void domainDependsOnNothingOutside() {
        noClasses().that().resideInAPackage(DOMAIN)
                .should().dependOnClassesThat().resideInAnyPackage(APPLICATION, ADAPTERS, BOOTSTRAP)
                .because("toutes les dépendances pointent vers le domaine (architecture hexagonale, ENF-01)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("l'application ne dépend que du domaine")
    void applicationDependsOnlyOnDomain() {
        noClasses().that().resideInAPackage(APPLICATION)
                .should().dependOnClassesThat().resideInAnyPackage(ADAPTERS, BOOTSTRAP)
                .because("les cas d'usage ne connaissent que les ports du domaine : un adaptateur se remplace "
                        + "sans les toucher (ARC-02, SOL-01)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("ni le domaine ni l'application ne font d'entrée-sortie")
    void coreDoesNoInputOutput() {
        noClasses().that().resideInAnyPackage(DOMAIN, APPLICATION)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "java.nio.file..", "java.net.http..", "javax.xml..", "org.w3c.dom..", "org.xml.sax..")
                .orShould().dependOnClassesThat().areAssignableTo(java.io.File.class)
                .orShould(GeneralCodingRules.ACCESS_STANDARD_STREAMS)
                .because("le cœur se teste en mémoire ; les entrées-sorties passent par ses ports, l'affichage "
                        + "par les écouteurs et les vues (ARC-01)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("aucun cycle entre paquetages")
    void noCycleBetweenPackages() {
        slices().matching("fr.univrouen.filesync.(**)")
                .should().beFreeOfCycles()
                .because("chaque paquetage se comprend et se remplace sans ceux qui dépendent de lui (ARC-01)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("les adaptateurs ignorent la racine de composition")
    void adaptersIgnoreBootstrap() {
        noClasses().that().resideInAPackage(ADAPTERS)
                .should().dependOnClassesThat().resideInAPackage(BOOTSTRAP)
                .because("seule la racine de composition connaît les classes concrètes de toutes les couches")
                .check(CLASSES);
    }

    @Test
    @DisplayName("les adaptateurs de côtés et de stockage s'ignorent l'un l'autre")
    void sideAndStorageAdaptersAreIndependent() {
        noClasses().that().resideInAPackage("fr.univrouen.filesync.adapters.replica..")
                .should().dependOnClassesThat().resideInAPackage("fr.univrouen.filesync.adapters.storage..")
                .because("un type de côté s'ajoute sans toucher au stockage des profils")
                .check(CLASSES);
        noClasses().that().resideInAPackage("fr.univrouen.filesync.adapters.storage..")
                .should().dependOnClassesThat().resideInAPackage("fr.univrouen.filesync.adapters.replica..")
                .because("le format de p.sync ne dépend d'aucun type de côté")
                .check(CLASSES);
    }

    @Test
    @DisplayName("les types de côtés s'ignorent : dossier local et collection WebDAV")
    void sideTypesAreIndependent() {
        noClasses().that().resideInAPackage("fr.univrouen.filesync.adapters.replica.local..")
                .should().dependOnClassesThat().resideInAPackage("fr.univrouen.filesync.adapters.replica.webdav..")
                .because("un type de côté s'ajoute ou se retire sans toucher aux autres (OCP)")
                .check(CLASSES);
        noClasses().that().resideInAPackage("fr.univrouen.filesync.adapters.replica.webdav..")
                .should().dependOnClassesThat().resideInAPackage("fr.univrouen.filesync.adapters.replica.local..")
                .because("un type de côté s'ajoute ou se retire sans toucher aux autres (OCP)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("les contrôleurs passent par la façade et confient l'affichage aux vues")
    void controllersGoThroughTheFacade() {
        noClasses().that().resideInAPackage("fr.univrouen.filesync.adapters.cli..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "fr.univrouen.filesync.application.execution..",
                        "fr.univrouen.filesync.application.store..",
                        "fr.univrouen.filesync.application.conflict..",
                        "fr.univrouen.filesync.domain.port..",
                        "fr.univrouen.filesync.domain.plan..",
                        "fr.univrouen.filesync.adapters.storage..",
                        "fr.univrouen.filesync.adapters.replica..",
                        "fr.univrouen.filesync.adapters.console..")
                .because("un contrôleur lit des arguments, appelle la façade et rend un code retour (MVC-01)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("les vues et les questions ignorent les contrôleurs et les adaptateurs de sortie")
    void viewsIgnoreControllers() {
        noClasses().that().resideInAnyPackage(
                        "fr.univrouen.filesync.adapters.view..", "fr.univrouen.filesync.adapters.console..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "fr.univrouen.filesync.adapters.cli..",
                        "fr.univrouen.filesync.adapters.storage..",
                        "fr.univrouen.filesync.adapters.replica..")
                .because("une vue affiche le modèle qu'on lui donne, quel que soit le contrôleur (MVC-01)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("seule la racine de composition touche aux flux standard")
    void onlyBootstrapTouchesStandardStreams() {
        noClasses().that().resideOutsideOfPackage(BOOTSTRAP)
                .should(GeneralCodingRules.ACCESS_STANDARD_STREAMS)
                .because("vues, contrôleurs et questions reçoivent leurs flux : ils se testent sans console (MVC-01)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("seuls les points d'entrée appellent System.exit")
    void onlyEntryPointsCallSystemExit() {
        noClasses().that().resideOutsideOfPackage(BOOTSTRAP)
                .should().callMethod(System.class, "exit", int.class)
                .because("le code retour se décide au point d'entrée, d'après le bilan (ARC-02)")
                .check(CLASSES);
    }

    @Test
    @DisplayName("aucun état global modifiable")
    void noMutableStaticField() {
        fields().that().areStatic()
                .should().beFinal()
                .because("un Singleton n'a pas d'état modifiable ; les services sont injectés (PAT-01, ENF-02)")
                .check(CLASSES);
    }
}
