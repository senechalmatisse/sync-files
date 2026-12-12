package fr.univrouen.filesync.adapters.replica.webdav;

import fr.univrouen.filesync.domain.state.RelativePath;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.List;
import java.util.Locale;

/**
 * Dates HTTP (RFC 9110, 5.6.7), telles que les donne {@code getlastmodified} : IMF-fixdate
 * ({@code Sun, 06 Nov 1994 08:49:37 GMT}), et les deux formats anciens que tout destinataire doit
 * encore accepter, RFC 850 ({@code Sunday, 06-Nov-94 08:49:37 GMT}) et asctime
 * ({@code Sun Nov  6 08:49:37 1994}). Toutes sont en UTC, à la seconde.
 */
final class HttpDates {

    /** RFC 850 : année sur deux chiffres, lue entre 1970 et 2069. */
    private static final DateTimeFormatter RFC_850 = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("EEEE, dd-MMM-")
            .appendValueReduced(ChronoField.YEAR, 2, 2, 1970)
            .appendPattern(" HH:mm:ss 'GMT'")
            .toFormatter(Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    /** asctime de C : jour du mois complété par une espace. */
    private static final DateTimeFormatter ASCTIME = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("EEE MMM ppd HH:mm:ss yyyy")
            .toFormatter(Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    private static final List<DateTimeFormatter> FORMATS =
            List.of(DateTimeFormatter.RFC_1123_DATE_TIME, RFC_850, ASCTIME);

    private HttpDates() {
    }

    /**
     * @param text une date HTTP
     * @return l'instant correspondant
     * @throws IllegalArgumentException si le texte ne suit aucun des trois formats
     */
    static Instant parse(String text) {
        String trimmed = text.strip();
        for (DateTimeFormatter format : FORMATS) {
            try {
                return ZonedDateTime.parse(trimmed, format).toInstant();
            } catch (DateTimeParseException e) {
                // format suivant
            }
        }
        throw new IllegalArgumentException("date HTTP illisible : « " + RelativePath.printable(trimmed) + " »");
    }
}
