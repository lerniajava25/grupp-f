package se.kommunfix.cases;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseSender;

/**
 * Approves (submits) a draft case and sends it right away, and sends a failed case again (retry).
 * Every status change goes through {@link Case#changeStatusTo}, so the rules of {@link CaseStatus}
 * apply and the history is written. A failed delivery is not an error for the caller: the case is
 * returned with status DELIVERY_FAILED.
 *
 * <p>Each method is one transaction that starts by locking the case's row ({@link
 * CaseRepository#findLockedById}). Two requests for the same case at the same time therefore run
 * one after the other, and the second one sees the first one's result: a case is never sent twice.
 * The changed case is saved when the transaction commits (JPA dirty checking); the new history
 * events are saved with it (cascade).
 */
@Service
public class CaseSubmissionService {

    private static final Logger log = LoggerFactory.getLogger(CaseSubmissionService.class);

    private final CaseRepository repository;
    private final CaseSender sender;

    public CaseSubmissionService(CaseRepository repository, CaseSender sender) {
        this.repository = repository;
        this.sender = sender;
    }

    /**
     * DRAFT → SUBMITTED, then sends: SENT, or DELIVERY_FAILED if the delivery fails.
     *
     * @throws CaseNotFoundException if there is no case with this id
     * @throws IllegalStatusChangeException if the case is not a DRAFT
     */
    @Transactional
    public CaseResponse submit(UUID id) {
        Case reported = lockedCase(id);
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        deliver(reported);
        return CaseResponse.from(reported);
    }

    /**
     * Sends a DELIVERY_FAILED case again: SENT, or still DELIVERY_FAILED (with another event).
     *
     * @throws CaseNotFoundException if there is no case with this id
     * @throws IllegalStatusChangeException if the case is not DELIVERY_FAILED
     * @throws DeliveryAttemptsExhaustedException if all delivery attempts are used
     */
    @Transactional
    public CaseResponse retry(UUID id) {
        Case reported = lockedCase(id);
        reported.checkRetryAllowed();
        deliver(reported);
        return CaseResponse.from(reported);
    }

    private Case lockedCase(UUID id) {
        return repository.findLockedById(id).orElseThrow(CaseNotFoundException::new);
    }

    /**
     * One delivery attempt. Any exception from the sender means "not delivered". Only the case id
     * and the exception type are logged, never the content (GDPR).
     */
    private void deliver(Case reported) {
        try {
            sender.send(toMessage(reported));
        } catch (RuntimeException e) {
            log.warn(
                    "Delivery of case {} failed ({})",
                    reported.getId(),
                    e.getClass().getSimpleName());
            reported.recordFailedDelivery();
            return;
        }
        reported.changeStatusTo(CaseStatus.SENT);
    }

    private static CaseMessage toMessage(Case reported) {
        return new CaseMessage(
                reported.getId(),
                reported.getTitle(),
                reported.getCategory().displayName(),
                reported.getDescription(),
                reported.getLatitude(),
                reported.getLongitude(),
                reported.getImageKey(),
                reported.getCreatedAt());
    }
}
