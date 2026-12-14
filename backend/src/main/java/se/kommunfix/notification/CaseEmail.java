package se.kommunfix.notification;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * What the municipality reads about a case: a plain-text email (never HTML, so nothing in a case
 * can inject markup), in Swedish. Pure: no Spring, no mail classes.
 *
 * @param messageId the same for every attempt of a case, so the recipient can spot a duplicate
 *     (delivery is at least once, docs/case-lifecycle.md)
 */
record CaseEmail(String subject, String body, String messageId, String attachmentName) {

    private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");
    private static final DateTimeFormatter REPORTED =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(SWEDEN);

    static CaseEmail of(CaseMessage message, String messageIdDomain) {
        String latitude = coordinate(message.latitude());
        String longitude = coordinate(message.longitude());
        String body =
                String.join(
                        "\n",
                        "Ett nytt ärende från KommunFix.",
                        "",
                        "Rubrik: " + message.title(),
                        "Kategori: " + message.category(),
                        "Kommun: " + message.municipalityName(),
                        "",
                        "Beskrivning:",
                        message.description(),
                        "",
                        "Position: " + latitude + ", " + longitude,
                        "Karta: https://www.openstreetmap.org/?mlat="
                                + latitude
                                + "&mlon="
                                + longitude
                                + "#map=18/"
                                + latitude
                                + "/"
                                + longitude,
                        "",
                        "Rapporterat: " + REPORTED.format(message.createdAt()) + " (svensk tid)",
                        "Ärende-id: " + message.caseId(),
                        "",
                        "Bilden från rapporten är bifogad.",
                        "",
                        "--",
                        "Detta meddelande skickades automatiskt av KommunFix.",
                        "");
        return new CaseEmail(
                "KommunFix-ärende: " + singleLine(message.title()),
                body,
                "<case-" + message.caseId() + "@" + messageIdDomain + ">",
                "arende-" + message.caseId() + ".jpg");
    }

    /** Six decimals (about 0.1 m) with a decimal point, whatever the default locale. */
    private static String coordinate(double degrees) {
        return String.format(Locale.ROOT, "%.6f", degrees);
    }

    /** A header value never contains line breaks or other control characters. */
    private static String singleLine(String text) {
        return text.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    }
}
