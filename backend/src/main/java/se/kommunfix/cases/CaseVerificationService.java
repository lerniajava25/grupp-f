package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.stereotype.Service;
import se.kommunfix.verification.VerificationResult;
import se.kommunfix.verification.VerificationService;

/**
 * A guest confirms the reporter's email address before the case is submitted (docs/api-cases.md): a
 * code goes to the case's reporter ({@link VerificationService}), and the right code submits the
 * case ({@link CaseSubmissionService#verifyReporterAndSubmit}). Not one transaction on purpose: the
 * verification commits its own (a wrong attempt must count), and the submit locks the case.
 */
@Service
public class CaseVerificationService {

    private final CaseRepository repository;
    private final VerificationService verification;
    private final CaseSubmissionService submission;

    public CaseVerificationService(
            CaseRepository repository,
            VerificationService verification,
            CaseSubmissionService submission) {
        this.repository = repository;
        this.verification = verification;
        this.submission = submission;
    }

    /**
     * Mails a code to the reporter of a draft.
     *
     * @throws CaseNotFoundException if there is no case with this id, or the proof does not open it
     * @throws IllegalStatusChangeException if the case is no longer a draft
     * @throws MissingReporterException if the case has no reporter
     * @throws se.kommunfix.verification.TooManyCodeMailsException if the address got enough codes
     * @throws se.kommunfix.verification.CodeMailFailedException if the mail could not be sent
     */
    public void requestCode(UUID id, CaseProof proof) {
        verification.sendCode(reporterEmailOfDraft(id, proof));
    }

    /**
     * Checks the code and, if it is right, submits the case.
     *
     * @return the case, now SUBMITTED
     * @throws CodeRejectedException if the code is wrong, expired or out of attempts
     * @throws CaseNotFoundException if there is no case with this id, or the proof does not open it
     * @throws IllegalStatusChangeException if the case is no longer a draft (the code is not used)
     * @throws MissingReporterException if the case has no reporter
     */
    public CaseResponse confirm(UUID id, String code, CaseProof proof) {
        VerificationResult result = verification.confirm(reporterEmailOfDraft(id, proof), code);
        if (result != VerificationResult.VERIFIED) {
            throw new CodeRejectedException(result);
        }
        return submission.verifyReporterAndSubmit(id);
    }

    private String reporterEmailOfDraft(UUID id, CaseProof proof) {
        Case reported =
                CaseAccess.require(
                        repository.findById(id).orElseThrow(CaseNotFoundException::new), proof);
        if (reported.getStatus() != CaseStatus.DRAFT) {
            throw new IllegalStatusChangeException(reported.getStatus(), CaseStatus.SUBMITTED);
        }
        if (reported.getReporter() == null) {
            throw new MissingReporterException();
        }
        return reported.getReporter().getEmail();
    }
}
