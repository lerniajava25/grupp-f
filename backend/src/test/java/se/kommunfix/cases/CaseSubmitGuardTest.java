package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import se.kommunfix.ai.Category;

/**
 * Submit is the reporter's approval of a DRAFT, and nothing else. It must stay so whatever {@link
 * CaseStatus} allows: once staff may send a NEEDS_ATTENTION case again (NEEDS_ATTENTION →
 * SUBMITTED, Block E), the public submit endpoint must still refuse that case, or a reporter could
 * bypass staff.
 */
class CaseSubmitGuardTest {

    private static Case draft() {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"));
    }

    /** A case brought to {@code status} through the allowed changes. */
    private static Case caseIn(CaseStatus status) {
        Case reported = draft();
        switch (status) {
            case DRAFT -> {}
            case SUBMITTED -> reported.changeStatusTo(CaseStatus.SUBMITTED);
            case SENT -> {
                reported.changeStatusTo(CaseStatus.SUBMITTED);
                reported.changeStatusTo(CaseStatus.SENT);
            }
            case DELIVERY_FAILED -> {
                reported.changeStatusTo(CaseStatus.SUBMITTED);
                reported.recordFailedDelivery();
            }
            case NEEDS_ATTENTION -> {
                reported.changeStatusTo(CaseStatus.SUBMITTED);
                reported.recordFailedDelivery();
                reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
            }
        }
        return reported;
    }

    private static List<CaseStatus> history(Case reported) {
        return reported.getEvents().stream().map(CaseEvent::getStatus).toList();
    }

    @Test
    void aDraftIsSubmittedAndDueForDeliveryAtOnce() {
        Case reported = draft();

        reported.submit();

        assertThat(reported.getStatus()).isEqualTo(CaseStatus.SUBMITTED);
        assertThat(history(reported)).containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED);
        assertThat(reported.getNextAttemptAt())
                .isEqualTo(reported.getEvents().get(1).getOccurredAt());
    }

    @ParameterizedTest
    @EnumSource(value = CaseStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    void onlyADraftCanBeSubmittedAndARefusalChangesNothing(CaseStatus status) {
        Case reported = caseIn(status);
        List<CaseStatus> before = history(reported);

        assertThatThrownBy(reported::submit)
                .isInstanceOfSatisfying(
                        IllegalStatusChangeException.class,
                        e -> {
                            assertThat(e.current()).isEqualTo(status);
                            assertThat(e.requested()).isEqualTo(CaseStatus.SUBMITTED);
                        });
        assertThat(reported.getStatus()).isEqualTo(status);
        assertThat(history(reported)).isEqualTo(before);
    }

    @Test
    void theSubmitServiceRefusesACaseThatNeedsAttention() {
        CaseRepository repository = mock(CaseRepository.class);
        UUID id = UUID.randomUUID();
        Case reported = caseIn(CaseStatus.NEEDS_ATTENTION);
        String key = CaseKey.generate();
        reported.protectWithKeyHash(CaseKey.hash(key));
        when(repository.findLockedById(id)).thenReturn(Optional.of(reported));

        assertThatThrownBy(() ->
                        new CaseSubmissionService(repository)
                                .submit(id, CaseProof.anonymous(List.of(key))))
                .isInstanceOfSatisfying(
                        IllegalStatusChangeException.class,
                        e -> assertThat(e.current()).isEqualTo(CaseStatus.NEEDS_ATTENTION));
        assertThat(reported.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(reported.isWaitingForDelivery()).isFalse();
    }
}
