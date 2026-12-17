package se.kommunfix.cases;

import java.time.Instant;
import java.util.UUID;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityResponse;

/**
 * A case in the staff list of cases that need attention (docs/api-cases.md). Minimum data: no
 * description, position or image, and never the municipality's contact address.
 *
 * @param municipality code and name; null for a case with no municipality
 * @param attemptsStarted delivery attempts begun before the delivery gave up
 * @param lastEventAt when the case last changed status (when it came to need attention)
 * @param reason why it needs attention
 * @param lastFailure the last failed delivery as a code ("Senaste fel"); null for a case that
 *     failed before the codes were stored (migration V11)
 */
public record NeedsAttentionCase(
        UUID id,
        String title,
        Category category,
        MunicipalityResponse municipality,
        Instant createdAt,
        int attemptsStarted,
        Instant lastEventAt,
        Reason reason,
        FailureReason lastFailure) {

    /** Why a case needs attention. */
    public enum Reason {
        /** No municipality, so no recipient; "send again" is refused until that changes. */
        NO_MUNICIPALITY,
        /** Every delivery attempt failed, or one failed permanently (e.g. address rejected). */
        DELIVERY_GAVE_UP
    }

    static NeedsAttentionCase from(Case found) {
        Instant lastEventAt = found.getCreatedAt();
        for (CaseEvent event : found.getEvents()) {
            if (event.getOccurredAt().isAfter(lastEventAt)) {
                lastEventAt = event.getOccurredAt();
            }
        }
        return new NeedsAttentionCase(
                found.getId(),
                found.getTitle(),
                found.getCategory(),
                found.getMunicipality() == null
                        ? null
                        : MunicipalityResponse.from(found.getMunicipality()),
                found.getCreatedAt(),
                found.getAttemptsStarted(),
                lastEventAt,
                found.getMunicipality() == null ? Reason.NO_MUNICIPALITY : Reason.DELIVERY_GAVE_UP,
                found.getLastFailure());
    }
}
