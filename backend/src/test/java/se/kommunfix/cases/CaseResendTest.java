package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.EnumSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;

/**
 * {@link Case#resend}: staff send a NEEDS_ATTENTION case again (docs/case-lifecycle.md). It gets
 * the full delivery schedule again (D3), and a case without a recipient is refused (D4).
 */
class CaseResendTest {

    private static Case needingAttention(Municipality municipality) {
        Case reported =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID(),
                        municipality);
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        for (int i = 0; i < 5; i++) {
            reported.startAttempt(Instant.now().plusSeconds(60));
        }
        reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
        return reported;
    }

    @Test
    void aCaseThatNeedsAttentionIsSubmittedDueNowWithTheFullScheduleAgain() {
        Case reported = needingAttention(mock(Municipality.class));
        Instant before = Instant.now().minusMillis(1);

        reported.resend();

        assertThat(reported.getStatus()).isEqualTo(CaseStatus.SUBMITTED);
        assertThat(reported.getAttemptsStarted()).isZero();
        assertThat(reported.getNextAttemptAt()).isBetween(before, Instant.now());
        assertThat(reported.getEvents())
                .extracting(CaseEvent::getStatus)
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.NEEDS_ATTENTION,
                        CaseStatus.SUBMITTED);
    }

    @Test
    void aCaseWithoutAMunicipalityIsRefusedAndNothingChanges() {
        Case reported = needingAttention(null);

        assertThatThrownBy(reported::resend).isInstanceOf(NoMunicipalityException.class);

        assertThat(reported.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(reported.getAttemptsStarted()).isEqualTo(5);
        assertThat(reported.getEvents()).hasSize(3);
    }

    @ParameterizedTest
    @EnumSource(value = CaseStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "NEEDS_ATTENTION")
    void onlyACaseThatNeedsAttentionCanBeSentAgain(CaseStatus status) {
        Case reported =
                new Case(
                        "Klotter",
                        "Klotter på muren.",
                        Category.GRAFFITI,
                        59.3293,
                        18.0686,
                        UUID.randomUUID(),
                        mock(Municipality.class));
        for (CaseStatus step : pathTo(status)) {
            reported.changeStatusTo(step);
        }
        int events = reported.getEvents().size();

        assertThatThrownBy(reported::resend)
                .isInstanceOfSatisfying(
                        IllegalStatusChangeException.class,
                        e -> assertThat(e.current()).isEqualTo(status));
        assertThat(reported.getStatus()).isEqualTo(status);
        assertThat(reported.getEvents()).hasSize(events);
    }

    private static EnumSet<CaseStatus> pathTo(CaseStatus status) {
        return switch (status) {
            case DRAFT -> EnumSet.noneOf(CaseStatus.class);
            case SUBMITTED -> EnumSet.of(CaseStatus.SUBMITTED);
            case SENT -> EnumSet.of(CaseStatus.SUBMITTED, CaseStatus.SENT);
            case DELIVERY_FAILED -> EnumSet.of(CaseStatus.SUBMITTED, CaseStatus.DELIVERY_FAILED);
            case NEEDS_ATTENTION -> throw new IllegalArgumentException();
        };
    }
}
