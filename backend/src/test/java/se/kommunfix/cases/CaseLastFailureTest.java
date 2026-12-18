package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;

/** The short reason code of a case's last failed delivery ({@link Case#getLastFailure}). */
class CaseLastFailureTest {

    private static Case submitted() {
        Case reported =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID(),
                        mock(Municipality.class));
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        return reported;
    }

    @Test
    void aNewCaseHasNoFailure() {
        assertThat(submitted().getLastFailure()).isNull();
    }

    @Test
    void theLatestFailureReplacesTheEarlierOne() {
        Case reported = submitted();

        reported.noteFailure(FailureReason.TEMPORARY_ERROR);
        reported.noteFailure(FailureReason.IMAGE_MISSING);

        assertThat(reported.getLastFailure()).isEqualTo(FailureReason.IMAGE_MISSING);
    }

    @Test
    void aDeliveredCaseHasNoFailureLeft() {
        Case reported = submitted();
        reported.startAttempt(Instant.now());
        reported.recordFailedAttempt(Instant.now());
        reported.noteFailure(FailureReason.TEMPORARY_ERROR);

        reported.changeStatusTo(CaseStatus.SENT);

        assertThat(reported.getLastFailure()).isNull();
    }

    @Test
    void theFailureStaysWhileTheCaseNeedsAttentionAndGoesWhenItIsSentAgain() {
        Case reported = submitted();
        reported.noteFailure(FailureReason.RECIPIENT_REJECTED);
        reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(reported.getLastFailure()).isEqualTo(FailureReason.RECIPIENT_REJECTED);

        reported.resend();

        assertThat(reported.getLastFailure()).isNull();
    }

    @Test
    void everyCodeIsShortUpperCaseAndNeverFreeText() {
        for (FailureReason reason : FailureReason.values()) {
            assertThat(reason.name()).matches("[A-Z][A-Z_]{1,31}");
        }
    }
}
