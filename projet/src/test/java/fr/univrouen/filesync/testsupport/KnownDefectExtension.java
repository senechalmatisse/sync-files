package fr.univrouen.filesync.testsupport;

import java.lang.reflect.Method;

import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.TestAbortedException;

/**
 * Exécute un test marqué {@link KnownDefect} en inversant son verdict.
 *
 * <ul>
 *   <li>échec d'assertion : l'anomalie est toujours là, le test est rapporté comme ignoré ;</li>
 *   <li>succès : l'anomalie semble corrigée, le test échoue pour que l'on retire l'annotation ;</li>
 *   <li>toute autre exception : elle remonte telle quelle, le test est en erreur.</li>
 * </ul>
 */
public final class KnownDefectExtension implements InvocationInterceptor {

    @Override
    public void interceptTestMethod(@NonNull Invocation<Void> invocation,
                                    ReflectiveInvocationContext<Method> invocationContext,
                                    @NonNull ExtensionContext extensionContext) throws Throwable {
        KnownDefect defect = invocationContext.getExecutable().getAnnotation(KnownDefect.class);
        if (defect == null) {
            invocation.proceed();
            return;
        }
        try {
            invocation.proceed();
        } catch (AssertionError stillPresent) {
            throw new TestAbortedException(
                    "Anomalie connue " + describe(defect) + " : " + firstLine(stillPresent.getMessage()),
                    stillPresent);
        }
        throw new AssertionFailedError("Ce test passe : l'anomalie " + describe(defect)
                + " semble corrigée. Retirer @KnownDefect pour en faire un test de non-régression.");
    }

    private static String describe(KnownDefect defect) {
        return defect.fixedBy().isBlank() ? defect.value() : defect.value() + " (" + defect.fixedBy() + ")";
    }

    private static String firstLine(String message) {
        if (message == null || message.isBlank()) {
            return "échec sans message";
        }
        int end = message.indexOf('\n');
        return end < 0 ? message : message.substring(0, end);
    }
}
