package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * {@link CaseSubmissionService}: a case is submitted only when its reporter's email address is
 * verified, either before (a logged-in user, later) or by a confirmed code.
 */
class CaseSubmissionVerificationTest {

    private final CaseRepository repository = mock(CaseRepository.class);
    private final CaseSubmissionService service = new CaseSubmissionService(repository);
    private final UUID id = UUID.randomUUID();
    private static final String KEY = CaseKey.generate();
    private static final CaseProof PROOF = CaseProof.anonymous(List.of(KEY));

    private Case stored(Case reported) {
        reported.protectWithKeyHash(CaseKey.hash(KEY));
        when(repository.findLockedById(id)).thenReturn(Optional.of(reported));
        return reported;
    }

    @Test
    void anUnverifiedReporterCannotSubmit() {
        Case reported = stored(CaseReporterTest.draftBy(CaseReporterTest.ANNA));

        assertThatThrownBy(() -> service.submit(id, PROOF))
                .isInstanceOf(ReporterNotVerifiedException.class);
        assertThat(reported.getStatus()).isEqualTo(CaseStatus.DRAFT);
    }

    @Test
    void aCaseWithoutAReporterCannotBeSubmitted() {
        Case reported = stored(CaseReporterTest.draftBy(null));

        assertThatThrownBy(() -> service.submit(id, PROOF))
                .isInstanceOf(ReporterNotVerifiedException.class);
        assertThat(reported.getStatus()).isEqualTo(CaseStatus.DRAFT);
    }

    @Test
    void aVerifiedReporterCanSubmit() {
        Case reported = CaseReporterTest.draftBy(CaseReporterTest.ANNA);
        reported.markReporterVerified();
        stored(reported);

        assertThat(service.submit(id, PROOF).status()).isEqualTo(CaseStatus.SUBMITTED);
    }

    @Test
    void aConfirmedCodeVerifiesTheReporterAndSubmits() {
        Case reported = stored(CaseReporterTest.draftBy(CaseReporterTest.ANNA));

        CaseResponse response = service.verifyReporterAndSubmit(id);

        assertThat(response.status()).isEqualTo(CaseStatus.SUBMITTED);
        assertThat(reported.isReporterVerified()).isTrue();
        assertThat(reported.isWaitingForDelivery()).isTrue();
    }

    @Test
    void aConfirmedCodeForACaseThatIsNoLongerADraftChangesNothing() {
        Case reported = CaseReporterTest.draftBy(CaseReporterTest.ANNA);
        reported.markReporterVerified();
        stored(reported);
        service.submit(id, PROOF);

        assertThatThrownBy(() -> service.verifyReporterAndSubmit(id))
                .isInstanceOf(IllegalStatusChangeException.class);
        assertThat(reported.getStatus()).isEqualTo(CaseStatus.SUBMITTED);
    }

    @Test
    void anUnknownCaseIsNotFound() {
        when(repository.findLockedById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.verifyReporterAndSubmit(id))
                .isInstanceOf(CaseNotFoundException.class);
    }
}
