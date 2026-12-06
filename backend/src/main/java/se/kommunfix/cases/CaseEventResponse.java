package se.kommunfix.cases;

import java.time.Instant;

/** One history row as the API returns it (GET /api/cases/{id}/events, docs/api-cases.md). */
public record CaseEventResponse(CaseStatus status, Instant occurredAt) {

    static CaseEventResponse from(CaseEvent event) {
        return new CaseEventResponse(event.getStatus(), event.getOccurredAt());
    }
}
