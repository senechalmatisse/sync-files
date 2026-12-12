package fr.univrouen.filesync.domain.action;

/**
 * Mise en forme commune des causes d'échec.
 */
final class Failures {

    private Failures() {
    }

    /**
     * @param error l'erreur levée par un côté
     * @return sa cause lisible, par exemple {@code AccessDeniedException : /home/u/A/f.txt}
     */
    static String describe(Exception error) {
        String message = error.getMessage();
        String type = error.getClass().getSimpleName();
        return message == null || message.isBlank() ? type : type + " : " + message;
    }
}
