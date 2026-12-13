package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approves (submits) a draft case. Nothing is sent here: the case becomes SUBMITTED and due for
 * delivery at once, and {@link CaseDeliveryService} sends it in the background, retrying by itself.
 * The status change goes through {@link Case#submit}, which accepts only a DRAFT (whatever {@link
 * CaseStatus} allows) and writes the history.
 *
 * <p>The transaction starts by locking the case's row ({@link CaseRepository#findLockedById}), so
 * two submits of the same case run one after the other and the second one is refused (409). That
 * makes pressing submit again always safe.
 *
 * <p>Only a case whose reporter's email address is verified is submitted: a guest confirms a code
 * ({@link CaseVerificationService}, which calls {@link #verifyReporterAndSubmit}); a logged-in user
 * with a verified address will have the case marked verified when it is created.
 */
@Service
public class CaseSubmissionService {

    private final CaseRepository repository;

    public CaseSubmissionService(CaseRepository repository) {
        this.repository = repository;
    }

    /**
     * DRAFT → SUBMITTED, due for delivery now.
     *
     * @throws CaseNotFoundException if there is no case with this id, or the proof does not open it
     * @throws IllegalStatusChangeException if the case is not a DRAFT
     * @throws ReporterNotVerifiedException if the reporter's email address is not verified
     */
    @Transactional
    public CaseResponse submit(UUID id, CaseProof proof) {
        Case reported =
                CaseAccess.require(
                        repository.findLockedById(id).orElseThrow(CaseNotFoundException::new),
                        proof);
        if (reported.getStatus() == CaseStatus.DRAFT && !reported.isReporterVerified()) {
            throw new ReporterNotVerifiedException();
        }
        reported.submit();
        return CaseResponse.from(reported);
    }

    /**
     * The reporter confirmed a code: the address is verified now, and DRAFT → SUBMITTED, both in
     * one transaction.
     *
     * @throws CaseNotFoundException if there is no case with this id
     * @throws IllegalStatusChangeException if the case is not a DRAFT (nothing changes)
     * @throws MissingReporterException if the case has no reporter
     */
    @Transactional
    public CaseResponse verifyReporterAndSubmit(UUID id) {
        Case reported = repository.findLockedById(id).orElseThrow(CaseNotFoundException::new);
        if (reported.getStatus() != CaseStatus.DRAFT) {
            throw new IllegalStatusChangeException(reported.getStatus(), CaseStatus.SUBMITTED);
        }
        reported.markReporterVerified();
        reported.submit();
        return CaseResponse.from(reported);
    }
}
