package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import se.kommunfix.verification.VerificationResult;
import se.kommunfix.verification.VerificationService;

/**
 * {@link CaseVerificationService}: the code goes to the case's reporter, and a confirmed code
 * submits the case. Repository, verification and submission are mocks.
 */
class CaseVerificationServiceTest {

    private final CaseRepository repository = mock(CaseRepository.class);
    private final VerificationService verification = mock(VerificationService.class);
    private final CaseSubmissionService submission = mock(CaseSubmissionService.class);
    private final CaseVerificationService service =
            new CaseVerificationService(repository, verification, submission);
    private final UUID id = UUID.randomUUID();

    private Case stored(Case reported) {
        when(repository.findById(id)).thenReturn(Optional.of(reported));
        return reported;
    }

    @Test
    void theCodeGoesToTheReportersAddress() {
        stored(CaseReporterTest.draftBy(CaseReporterTest.ANNA));

        service.requestCode(id);

        verify(verification).sendCode("anna.andersson@example.se");
    }

    @Test
    void noCodeForAnUnknownCase() {
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requestCode(id)).isInstanceOf(CaseNotFoundException.class);
        verify(verification, never()).sendCode(anyString());
    }

    @Test
    void noCodeForACaseThatIsNoLongerADraft() {
        Case reported = stored(CaseReporterTest.draftBy(CaseReporterTest.ANNA));
        reported.markReporterVerified();
        reported.changeStatusTo(CaseStatus.SUBMITTED);

        assertThatThrownBy(() -> service.requestCode(id))
                .isInstanceOf(IllegalStatusChangeException.class);
        verify(verification, never()).sendCode(anyString());
    }

    @Test
    void noCodeForACaseWithoutAReporter() {
        stored(CaseReporterTest.draftBy(null));

        assertThatThrownBy(() -> service.requestCode(id))
                .isInstanceOf(MissingReporterException.class);
        verify(verification, never()).sendCode(anyString());
    }

    @Test
    void aConfirmedCodeSubmitsTheCase() {
        stored(CaseReporterTest.draftBy(CaseReporterTest.ANNA));
        when(verification.confirm("anna.andersson@example.se", "042917"))
                .thenReturn(VerificationResult.VERIFIED);
        CaseResponse submitted = mock(CaseResponse.class);
        when(submission.verifyReporterAndSubmit(id)).thenReturn(submitted);

        assertThat(service.confirm(id, "042917")).isSameAs(submitted);
    }

    @ParameterizedTest
    @EnumSource(
            value = VerificationResult.class,
            names = {"WRONG_CODE", "EXPIRED", "TOO_MANY_ATTEMPTS"})
    void aRejectedCodeSubmitsNothingAndSaysWhy(VerificationResult result) {
        stored(CaseReporterTest.draftBy(CaseReporterTest.ANNA));
        when(verification.confirm("anna.andersson@example.se", "042917")).thenReturn(result);

        assertThatThrownBy(() -> service.confirm(id, "042917"))
                .isInstanceOf(CodeRejectedException.class)
                .extracting(e -> ((CodeRejectedException) e).result())
                .isEqualTo(result);
        verify(submission, never()).verifyReporterAndSubmit(any());
    }

    @Test
    void aCodeForACaseThatIsNoLongerADraftIsNotEvenChecked() {
        Case reported = stored(CaseReporterTest.draftBy(CaseReporterTest.ANNA));
        reported.markReporterVerified();
        reported.changeStatusTo(CaseStatus.SUBMITTED);

        assertThatThrownBy(() -> service.confirm(id, "042917"))
                .isInstanceOf(IllegalStatusChangeException.class);
        verify(verification, never()).confirm(anyString(), anyString());
    }

    @Test
    void aCodeForACaseWithoutAReporterIsNotChecked() {
        stored(CaseReporterTest.draftBy(null));

        assertThatThrownBy(() -> service.confirm(id, "042917"))
                .isInstanceOf(MissingReporterException.class);
        verify(verification, never()).confirm(anyString(), anyString());
    }
}
