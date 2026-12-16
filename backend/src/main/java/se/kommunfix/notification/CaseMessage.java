package se.kommunfix.notification;

import java.time.Instant;
import java.util.UUID;

/**
 * What the recipient gets about a case. Built by se.kommunfix.cases; this package does not know the
 * case classes. The content can be personal data: {@link #toString()} shows the id only, so the
 * message can never end up in a log by accident.
 *
 * @param recipient where the case is sent: the municipality's contact address from the registry, or
 *     Trafikverket's for a road case on a state road (placeholders under kommunfix.example)
 * @param municipalityName the name of the municipality at the position, e.g. "Göteborg"
 * @param category Swedish category name, e.g. "Gatubelysning"
 * @param imageKey key of the case's image in private storage
 * @param reporter who reported the case; null only for a case from before reporters (migration V7)
 * @param recipientName "Trafikverket" or the municipality's name
 * @param roadOwner who maintains the road at the position: "STATE", "MUNICIPAL" or "PRIVATE"; null
 *     if the case is not about a road, there is none within 25 m, or the owner is unknown
 * @param roadNumber the road's number, e.g. "40" or "E6.20"; null if there is none
 */
public record CaseMessage(
        UUID caseId,
        String recipient,
        String municipalityName,
        String title,
        String category,
        String description,
        double latitude,
        double longitude,
        UUID imageKey,
        Instant createdAt,
        CaseReporter reporter,
        String recipientName,
        String roadOwner,
        String roadNumber) {

    /** A message to the municipality, not about a road. */
    public CaseMessage(
            UUID caseId,
            String recipient,
            String municipalityName,
            String title,
            String category,
            String description,
            double latitude,
            double longitude,
            UUID imageKey,
            Instant createdAt,
            CaseReporter reporter) {
        this(
                caseId,
                recipient,
                municipalityName,
                title,
                category,
                description,
                latitude,
                longitude,
                imageKey,
                createdAt,
                reporter,
                municipalityName,
                null,
                null);
    }

    /** A message without a reporter: a case from before reporters (migration V7). */
    public CaseMessage(
            UUID caseId,
            String recipient,
            String municipalityName,
            String title,
            String category,
            String description,
            double latitude,
            double longitude,
            UUID imageKey,
            Instant createdAt) {
        this(
                caseId,
                recipient,
                municipalityName,
                title,
                category,
                description,
                latitude,
                longitude,
                imageKey,
                createdAt,
                null);
    }

    @Override
    public String toString() {
        return "CaseMessage[caseId=" + caseId + "]";
    }
}
