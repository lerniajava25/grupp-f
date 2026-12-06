package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;

/** Status changes and history of a {@link Case}, without Spring or a database. */
class CaseTest {

    private static Case draft() {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"));
    }

    private static Case failedOnce() {
        Case reported = draft();
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        reported.recordFailedDelivery();
        return reported;
    }

    @Test
    void aNewCaseHasOneDraftEventAtItsCreationTime() {
        Case reported = draft();

        assertThat(reported.getEvents()).hasSize(1);
        assertThat(reported.getEvents().get(0).getStatus()).isEqualTo(CaseStatus.DRAFT);
        assertThat(reported.getEvents().get(0).getOccurredAt()).isEqualTo(reported.getCreatedAt());
    }

    @Test
    void anAllowedChangeSetsTheStatusAndAddsAnEvent() {
        Case reported = draft();

        reported.changeStatusTo(CaseStatus.SUBMITTED);

        assertThat(reported.getStatus()).isEqualTo(CaseStatus.SUBMITTED);
        assertThat(reported.getEvents())
                .extracting(CaseEvent::getStatus)
                .containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED);
        assertThat(reported.getEvents().get(1).getOccurredAt())
                .isAfterOrEqualTo(reported.getCreatedAt());
    }

    @Test
    void aChangeThatCaseStatusDoesNotAllowIsRejectedAndChangesNothing() {
        Case reported = draft();

        assertThatThrownBy(() -> reported.changeStatusTo(CaseStatus.SENT))
                .isInstanceOfSatisfying(
                        IllegalStatusChangeException.class,
                        e -> {
                            assertThat(e.current()).isEqualTo(CaseStatus.DRAFT);
                            assertThat(e.requested()).isEqualTo(CaseStatus.SENT);
                        });
        assertThat(reported.getStatus()).isEqualTo(CaseStatus.DRAFT);
        assertThat(reported.getEvents()).hasSize(1);
    }

    @Test
    void theHistoryCannotBeChangedFromOutside() {
        Case reported = draft();

        assertThatThrownBy(() -> reported.getEvents().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // ---------------------------------------------------------------- failed deliveries

    @Test
    void aFailedFirstDeliveryMakesASubmittedCaseDeliveryFailed() {
        Case reported = failedOnce();

        assertThat(reported.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(reported.getEvents())
                .extracting(CaseEvent::getStatus)
                .containsExactly(
                        CaseStatus.DRAFT, CaseStatus.SUBMITTED, CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void anotherFailedDeliveryAddsAnotherDeliveryFailedEvent() {
        Case reported = failedOnce();

        reported.recordFailedDelivery();

        assertThat(reported.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(reported.getEvents())
                .extracting(CaseEvent::getStatus)
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void aDraftCannotHaveAFailedDelivery() {
        Case reported = draft();

        assertThatThrownBy(reported::recordFailedDelivery)
                .isInstanceOf(IllegalStatusChangeException.class);
        assertThat(reported.getEvents()).hasSize(1);
    }

    // ---------------------------------------------------------------- delivery attempts

    @Test
    void everySentOrFailedEventIsOneDeliveryAttempt() {
        Case reported = draft();
        assertThat(reported.deliveryAttempts()).isZero();

        reported.changeStatusTo(CaseStatus.SUBMITTED);
        assertThat(reported.deliveryAttempts()).isZero();

        reported.recordFailedDelivery();
        reported.recordFailedDelivery();
        assertThat(reported.deliveryAttempts()).isEqualTo(2);

        reported.changeStatusTo(CaseStatus.SENT);
        assertThat(reported.deliveryAttempts()).isEqualTo(3);
    }

    @Test
    void theLimitIsThreeAttemptsInTotal() {
        assertThat(Case.MAX_DELIVERY_ATTEMPTS).isEqualTo(3);
    }

    @Test
    void aRetryIsAllowedForAFailedCaseBelowTheLimit() {
        Case reported = failedOnce();
        reported.recordFailedDelivery();

        reported.checkRetryAllowed();

        assertThat(reported.deliveryAttempts()).isEqualTo(Case.MAX_DELIVERY_ATTEMPTS - 1);
    }

    @Test
    void aRetryAfterThreeFailedAttemptsIsRejected() {
        Case reported = failedOnce();
        reported.recordFailedDelivery();
        reported.recordFailedDelivery();

        assertThatThrownBy(reported::checkRetryAllowed)
                .isInstanceOf(DeliveryAttemptsExhaustedException.class);
        assertThat(reported.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void onlyAFailedCaseCanBeRetried() {
        Case draft = draft();
        Case sent = draft();
        sent.changeStatusTo(CaseStatus.SUBMITTED);
        sent.changeStatusTo(CaseStatus.SENT);

        assertThatThrownBy(draft::checkRetryAllowed)
                .isInstanceOf(IllegalStatusChangeException.class);
        assertThatThrownBy(sent::checkRetryAllowed)
                .isInstanceOf(IllegalStatusChangeException.class);
    }
}
