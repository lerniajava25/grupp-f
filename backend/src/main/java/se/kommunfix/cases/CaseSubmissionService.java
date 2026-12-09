package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approves (submits) a draft case. Nothing is sent here: the case becomes SUBMITTED and due for
 * delivery at once, and {@link CaseDeliveryService} sends it in the background, retrying by itself.
 * The status change goes through {@link Case#changeStatusTo}, so the rules of {@link CaseStatus}
 * apply and the history is written.
 *
 * <p>The transaction starts by locking the case's row ({@link CaseRepository#findLockedById}), so
 * two submits of the same case run one after the other and the second one is refused (409). That
 * makes pressing submit again always safe.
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
     * @throws CaseNotFoundException if there is no case with this id
     * @throws IllegalStatusChangeException if the case is not a DRAFT
     */
    @Transactional
    public CaseResponse submit(UUID id) {
        Case reported = repository.findLockedById(id).orElseThrow(CaseNotFoundException::new);
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        return CaseResponse.from(reported);
    }
}
