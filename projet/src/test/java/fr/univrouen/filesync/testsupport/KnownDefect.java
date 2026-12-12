package fr.univrouen.filesync.testsupport;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Marque un test qui échoue tant qu'une anomalie connue du document de revue n'est pas corrigée.
 *
 * <p>Le test s'exécute normalement. S'il échoue sur une assertion, il est rapporté comme
 * ignoré, avec l'identifiant du constat : le build reste vert et l'échec attendu reste visible.
 * S'il réussit, il échoue en demandant de retirer l'annotation : une correction ne passe pas
 * inaperçue, et le test redevient un test de non-régression ordinaire.</p>
 *
 * <p>Toute autre exception (erreur d'entrée-sortie du test, délai dépassé...) fait échouer
 * le test : l'annotation ne masque que l'anomalie qu'elle décrit.</p>
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(KnownDefectExtension.class)
public @interface KnownDefect {

    /**
     * Identifiant du constat dans le document de revue, par exemple {@code BUG-01}.
     *
     * @return l'identifiant du constat
     */
    String value();

    /**
     * Lot du plan d'action qui doit corriger l'anomalie, par exemple {@code lot 1}.
     *
     * @return le lot prévu, ou une chaîne vide s'il n'est pas fixé
     */
    String fixedBy() default "";
}
