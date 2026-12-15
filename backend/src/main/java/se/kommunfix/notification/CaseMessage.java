package se.kommunfix.notification;

import java.time.Instant;
import java.util.UUID;

/**
 * What the recipient gets about a case. Built by se.kommunfix.cases; this package does not know the
 * case classes. The content can be personal data: {@link #toString()} shows the id only, so the
 * message can never end up in a log by accident.
 *
 * @param recipient the municipality's contact address from the registry (a placeholder under
 *     kommunfix.example for now)
 * @param municipalityName the municipality's name, e.g. "Göteborg"
 * @param category Swedish category name, e.g. "Gatubelysning"
 * @param imageKey key of the case's image in private storage
 * @param reporter who reported the case; null only for a case from before reporters (migration V7)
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
        CaseReporter reporter) {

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
