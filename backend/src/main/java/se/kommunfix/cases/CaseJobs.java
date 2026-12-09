package se.kommunfix.cases;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * The two background jobs: delivery of submitted cases and deletion of expired drafts. Both run on
 * Spring's single scheduler thread with a fixed delay, so a run never overlaps the previous one.
 * Created only by {@link CaseJobsConfiguration}.
 *
 * <p>A failing run is logged with its exception type only, never the message or stack trace (a
 * database message can quote a row's content); the next run tries again.
 */
class CaseJobs {

    private static final Logger log = LoggerFactory.getLogger(CaseJobs.class);

    private final CaseDeliveryService delivery;
    private final DraftCleanupService cleanup;

    CaseJobs(CaseDeliveryService delivery, DraftCleanupService cleanup) {
        this.delivery = delivery;
        this.cleanup = cleanup;
    }

    @Scheduled(fixedDelayString = "${kommunfix.delivery.poll-interval}")
    void deliverDueCases() {
        try {
            delivery.deliverDueCases();
        } catch (RuntimeException e) {
            log.warn("Delivery run failed ({})", e.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${kommunfix.cleanup.interval}")
    void deleteExpiredDrafts() {
        try {
            cleanup.deleteExpiredDrafts();
        } catch (RuntimeException e) {
            log.warn("Draft clean-up run failed ({})", e.getClass().getSimpleName());
        }
    }
}
