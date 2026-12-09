package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;

/**
 * A {@link Case}'s delivery state for the background job: the attempt counter and the due time.
 * Without Spring or a database.
 */
class CaseDeliveryStateTest {

    private static final Instant LEASE_UNTIL = Instant.parse("2030-01-01T00:10:00Z");
    private static final Instant NEXT = Instant.parse("2030-01-01T00:05:00Z");

    private static Case draft() {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"));
    }

    private static Case submitted() {
        Case reported = draft();
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        return reported;
    }

    @Test
    void aDraftIsNotWaitingForDelivery() {
        Case reported = draft();

        assertThat(reported.getAttemptsStarted()).isZero();
        assertThat(reported.getNextAttemptAt()).isNull();
        assertThat(reported.isWaitingForDelivery()).isFalse();
    }

    @Test
    void aSubmittedCaseIsDueAtOnce() {
        Case reported = submitted();

        assertThat(reported.isWaitingForDelivery()).isTrue();
        assertThat(reported.getNextAttemptAt())
                .isEqualTo(reported.getEvents().get(1).getOccurredAt());
    }

    @Test
    void startingAnAttemptCountsItAndHoldsTheCaseUntilTheLeaseEnds() {
        Case reported = submitted();

        reported.startAttempt(LEASE_UNTIL);

        assertThat(reported.getAttemptsStarted()).isEqualTo(1);
        assertThat(reported.getNextAttemptAt()).isEqualTo(LEASE_UNTIL);
        assertThat(reported.getStatus()).isEqualTo(CaseStatus.SUBMITTED);
        assertThat(reported.getEvents()).hasSize(2);
    }

    @Test
    void onlyACaseWaitingForDeliveryCanStartAnAttempt() {
        Case reported = draft();

        assertThatThrownBy(() -> reported.startAttempt(LEASE_UNTIL))
                .isInstanceOf(IllegalStateException.class);
        assertThat(reported.getAttemptsStarted()).isZero();
    }

    @Test
    void aFailedAttemptRecordsTheFailureAndBooksTheNextOne() {
        Case reported = submitted();
        reported.startAttempt(LEASE_UNTIL);

        reported.recordFailedAttempt(NEXT);

        assertThat(reported.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(reported.getNextAttemptAt()).isEqualTo(NEXT);
        assertThat(reported.isWaitingForDelivery()).isTrue();
        assertThat(reported.getEvents())
                .extracting(CaseEvent::getStatus)
                .containsExactly(
                        CaseStatus.DRAFT, CaseStatus.SUBMITTED, CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void aSentCaseIsNoLongerDue() {
        Case reported = submitted();
        reported.startAttempt(LEASE_UNTIL);

        reported.changeStatusTo(CaseStatus.SENT);

        assertThat(reported.getNextAttemptAt()).isNull();
        assertThat(reported.isWaitingForDelivery()).isFalse();
    }

    @Test
    void aCaseThatNeedsAttentionIsNoLongerDue() {
        Case reported = submitted();
        reported.startAttempt(LEASE_UNTIL);
        reported.recordFailedAttempt(NEXT);

        reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);

        assertThat(reported.getNextAttemptAt()).isNull();
        assertThat(reported.isWaitingForDelivery()).isFalse();
        assertThat(reported.getEvents())
                .extracting(CaseEvent::getStatus)
                .endsWith(CaseStatus.DELIVERY_FAILED, CaseStatus.NEEDS_ATTENTION);
    }
}
