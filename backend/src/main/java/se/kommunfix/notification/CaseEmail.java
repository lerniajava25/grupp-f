package se.kommunfix.notification;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
        List<String> lines = new ArrayList<>();
        Collections.addAll(
                lines,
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
                "");
        reporter(lines, message.reporter());
        Collections.addAll(
                lines,
                "Rapporterat: " + REPORTED.format(message.createdAt()) + " (svensk tid)",
                "Ärende-id: " + message.caseId(),
                "",
                "Bilden från rapporten är bifogad.",
                "",
                "--",
                "Detta meddelande skickades automatiskt av KommunFix.",
                "");
        String body = String.join("\n", lines);
        return new CaseEmail(
                "KommunFix-ärende: " + singleLine(message.title()),
                body,
                "<case-" + message.caseId() + "@" + messageIdDomain + ">",
                "arende-" + message.caseId() + ".jpg");
    }

    /**
     * Who reported the case. The address was confirmed with a code before the case was submitted.
     * Phone and address only if given. Nothing for a case from before reporters.
     */
    private static void reporter(List<String> lines, CaseReporter reporter) {
        if (reporter == null) {
            return;
        }
        lines.add("Anmälare:");
        lines.add("Namn: " + reporter.firstName() + " " + reporter.lastName());
        lines.add("E-post: " + reporter.email() + " (bekräftad)");
        if (reporter.phone() != null) {
            lines.add("Telefon: " + reporter.phone());
        }
        if (reporter.address() != null) {
            lines.add("Adress: " + reporter.address());
        }
        lines.add("");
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
