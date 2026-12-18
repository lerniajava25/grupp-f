package se.kommunfix.cases;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseSender;
import se.kommunfix.notification.PermanentDeliveryFailureException;

/**
 * Delivers submitted cases in the background, with automatic retries (docs/case-lifecycle.md).
 * Called by the scheduled job in {@link CaseJobsConfiguration}; tests call it directly.
 *
 * <p>One run has three steps, so the sender never runs inside a transaction (a slow mail server
 * never holds a database lock):
 *
 * <ol>
 *   <li><b>Claim</b> (one short transaction): the due cases are read with {@code FOR UPDATE SKIP
 *       LOCKED}, each attempt is counted and the case is held until the lease ends. Another backend
 *       instance therefore never picks the same case: it skips the locked rows, and once this
 *       transaction commits the cases are no longer due.
 *   <li><b>Send</b> each claimed case, outside any transaction.
 *   <li><b>Record</b> (one transaction per case): SENT; or DELIVERY_FAILED with the next attempt
 *       booked after the policy's pause; or, after the last attempt or a permanent error ({@link
 *       PermanentDeliveryFailureException}: retrying cannot help), NEEDS_ATTENTION and one ERROR
 *       log line. A case without a municipality has no recipient: it goes to NEEDS_ATTENTION at
 *       once, unsent. A result is dropped if the case was taken over meanwhile (its lease ran out
 *       and another worker started a newer attempt).
 * </ol>
 *
 * <p>The lease must cover a whole batch (batch-size × {@link CaseSender#maxSendTime()}); the
 * service refuses to start otherwise.
 *
 * <p>Delivery is at least once: if the backend stops after sending but before recording, the case
 * is sent again when its lease ends. Only case ids and exception types are logged, never content.
 */
@Service
public final class CaseDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(CaseDeliveryService.class);
    private static final String GAVE_UP = "automatic delivery gave up";
    private static final String PERMANENT = "delivery failed permanently";

    /** What one attempt gave. */
    private enum Outcome {
        DELIVERED(null),
        /** Not delivered; another attempt may work (the normal retries). */
        FAILED(FailureReason.TEMPORARY_ERROR),
        /** Not delivered, and retrying cannot help: the remaining attempts are skipped. */
        FAILED_PERMANENTLY(FailureReason.DELIVERY_REJECTED),
        /** Permanent: the recipient's mail server refused the address. */
        RECIPIENT_REJECTED(FailureReason.RECIPIENT_REJECTED),
        /** Permanent: the case's image is not in storage. */
        IMAGE_MISSING(FailureReason.IMAGE_MISSING);

        /** What the case stores about it ("Senaste fel"): a code, never the exception's text. */
        private final FailureReason reason;

        Outcome(FailureReason reason) {
            this.reason = reason;
        }

        boolean permanent() {
            return this != DELIVERED && this != FAILED;
        }

        static Outcome of(PermanentDeliveryFailureException e) {
            return switch (e.failure()) {
                case RECIPIENT_REJECTED -> RECIPIENT_REJECTED;
                case IMAGE_MISSING -> IMAGE_MISSING;
                case OTHER -> FAILED_PERMANENTLY;
            };
        }
    }

    private final CaseRepository repository;
    private final CaseSender sender;
    private final DeliveryPolicy policy;
    private final DeliveryProperties properties;
    private final Clock clock;
    private final TransactionOperations transactions;

    /** One claimed attempt: the case, which attempt it is, and what to send. */
    private record Claim(UUID caseId, int attempt, CaseMessage message) {}

    public CaseDeliveryService(
            CaseRepository repository,
            CaseSender sender,
            DeliveryPolicy policy,
            DeliveryProperties properties,
            Clock clock,
            TransactionOperations transactions) {
        requireLeaseCoversBatch(sender, properties);
        this.repository = repository;
        this.sender = sender;
        this.policy = policy;
        this.properties = properties;
        this.clock = clock;
        this.transactions = transactions;
    }

    /**
     * All cases of one batch are claimed at once with the same lease and then sent one after
     * another, so the lease must cover the whole batch. Otherwise a case still waiting in a slow
     * batch could be claimed and sent a second time by another worker. Checked at startup.
     */
    private static void requireLeaseCoversBatch(CaseSender sender, DeliveryProperties properties) {
        Duration batch = sender.maxSendTime().multipliedBy(properties.batchSize());
        if (batch.compareTo(properties.lease()) >= 0) {
            throw new IllegalStateException(
                    "kommunfix.delivery.batch-size ("
                            + properties.batchSize()
                            + ") × the sender's longest send ("
                            + sender.maxSendTime()
                            + ") must stay below kommunfix.delivery.lease ("
                            + properties.lease()
                            + "): lower the batch size or raise the lease");
        }
    }

    /**
     * Sends every due case (at most {@code batch-size}) once.
     *
     * @return how many delivery attempts this run made
     */
    public int deliverDueCases() {
        List<Claim> claims = transactions.execute(status -> claimDueCases());
        if (claims == null) {
            return 0;
        }
        for (Claim claim : claims) {
            deliver(claim);
        }
        return claims.size();
    }

    private List<Claim> claimDueCases() {
        Instant now = clock.instant();
        List<Claim> claims = new ArrayList<>();
        for (Case due : repository.findDueForDelivery(now, Limit.of(properties.batchSize()))) {
            if (due.getMunicipality() == null) {
                // No recipient (a case from before migration V6 outside every municipality).
                // Retrying cannot help: a person has to look at it.
                giveUp(due, FailureReason.NO_MUNICIPALITY, "it has no municipality to send it to");
                continue;
            }
            if (due.getAttemptsStarted() >= policy.maxAttempts()) {
                // Every attempt started but none reported back: sending this case keeps crashing
                // the backend. A person has to look at it.
                giveUp(due, FailureReason.ATTEMPTS_EXHAUSTED, GAVE_UP);
                continue;
            }
            due.startAttempt(now.plus(properties.lease()));
            claims.add(new Claim(due.getId(), due.getAttemptsStarted(), CaseMessages.of(due)));
        }
        return claims;
    }

    private void deliver(Claim claim) {
        Outcome outcome = send(claim);
        try {
            transactions.executeWithoutResult(status -> record(claim, outcome));
        } catch (RuntimeException e) {
            // Not saved: the case is due again when its lease ends. Only the type is logged: a
            // database message can quote the row's content.
            log.warn(
                    "Result of delivery attempt {} of case {} could not be saved ({})",
                    claim.attempt(),
                    claim.caseId(),
                    e.getClass().getSimpleName());
        }
    }

    /**
     * One delivery attempt. Any exception from the sender means "not delivered"; a {@link
     * PermanentDeliveryFailureException} means that retrying cannot help either.
     */
    private Outcome send(Claim claim) {
        try {
            sender.send(claim.message());
            return Outcome.DELIVERED;
        } catch (PermanentDeliveryFailureException e) {
            log.warn(
                    "Delivery of case {} failed permanently ({})",
                    claim.caseId(),
                    e.getClass().getSimpleName());
            return Outcome.of(e);
        } catch (RuntimeException e) {
            log.warn(
                    "Delivery of case {} failed ({})",
                    claim.caseId(),
                    e.getClass().getSimpleName());
            return Outcome.FAILED;
        }
    }

    private void record(Claim claim, Outcome outcome) {
        Optional<Case> found = repository.findLockedById(claim.caseId());
        if (found.isEmpty()) {
            return;
        }
        Case reported = found.get();
        if (!reported.isWaitingForDelivery() || reported.getAttemptsStarted() != claim.attempt()) {
            log.warn(
                    "Result of delivery attempt {} of case {} dropped: the case was taken over",
                    claim.attempt(),
                    claim.caseId());
            return;
        }
        if (outcome == Outcome.DELIVERED) {
            reported.changeStatusTo(CaseStatus.SENT);
            return;
        }
        if (outcome.permanent()) {
            // The attempt still shows in the history (DELIVERY_FAILED) before the case gives up.
            reported.recordFailedDelivery();
            giveUp(reported, outcome.reason, PERMANENT);
            return;
        }
        Optional<Instant> next = policy.nextAttemptAt(claim.attempt(), clock.instant());
        if (next.isPresent()) {
            reported.recordFailedAttempt(next.get());
            reported.noteFailure(outcome.reason);
        } else {
            reported.recordFailedDelivery();
            giveUp(reported, FailureReason.ATTEMPTS_EXHAUSTED, GAVE_UP);
        }
    }

    /**
     * The one ERROR line monitoring can alert on: the case id and a fixed reason, no content. The
     * case keeps the reason as a code for the staff list.
     */
    private static void giveUp(Case reported, FailureReason code, String reason) {
        reported.noteFailure(code);
        reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
        log.error("Case {} needs attention: {}", reported.getId(), reason);
    }
}
