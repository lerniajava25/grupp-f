package se.kommunfix.notification;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the municipality reads about a case: a plain-text email (never HTML, so nothing in a case
 * can inject markup), in Swedish. Pure: no Spring, no mail classes.
 *
 * @param messageId the same for every attempt of a case, so the recipient can spot a duplicate
 *     (delivery is at least once, docs/case-lifecycle.md)
 */
record CaseEmail(String subject, String body, String messageId, String attachmentName) {

    private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");
    private static final String PRIVATE = "PRIVATE";
    private static final Map<String, String> OWNERS =
            Map.of("STATE", "statlig (Trafikverket)", "MUNICIPAL", "kommunal", PRIVATE, "enskild");
    private static final String PRIVATE_ROAD_NOTE =
            "Obs! Vägen sköts av en enskild väghållare (till exempel en vägförening), inte av"
                    + " kommunen. Ärendet skickas ändå till er, så att ni kan hänvisa det vidare.";
    private static final DateTimeFormatter REPORTED =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(SWEDEN);

    static CaseEmail of(CaseMessage message, String messageIdDomain) {
        String latitude = coordinate(message.latitude());
        String longitude = coordinate(message.longitude());
        List<String> lines = new ArrayList<>();
        lines.add("Ett nytt ärende från KommunFix.");
        lines.add("");
        if (PRIVATE.equals(message.roadOwner())) {
            Collections.addAll(lines, PRIVATE_ROAD_NOTE, "");
        }
        Collections.addAll(lines, "Rubrik: " + message.title(), "Kategori: " + message.category());
        if (message.recipientName() != null
                && !message.recipientName().equals(message.municipalityName())) {
            lines.add("Mottagare: " + message.recipientName());
        }
        lines.add("Kommun: " + message.municipalityName());
        road(lines, message);
        Collections.addAll(
                lines,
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
     * The road at the position (docs/api-road-owners.md), only if the case is about one: its number
     * and who maintains it. Nothing for other cases, so their email is unchanged.
     */
    private static void road(List<String> lines, CaseMessage message) {
        if (message.roadNumber() != null) {
            lines.add("Väg: " + message.roadNumber());
        }
        String owner = message.roadOwner() == null ? null : OWNERS.get(message.roadOwner());
        if (owner != null) {
            lines.add("Väghållare: " + owner);
        }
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
