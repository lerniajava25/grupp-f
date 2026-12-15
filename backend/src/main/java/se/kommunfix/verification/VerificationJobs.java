package se.kommunfix.verification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes code rows a day old, every hour. Runs only with {@code kommunfix.jobs.enabled=true}, as
 * the case jobs (never in tests, which call {@link VerificationService#deleteOldCodes} directly).
 */
@Component
@ConditionalOnBooleanProperty("kommunfix.jobs.enabled")
class VerificationJobs {

    private final VerificationService verification;

    VerificationJobs(VerificationService verification) {
        this.verification = verification;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    void deleteOldCodes() {
        verification.deleteOldCodes();
    }
}
