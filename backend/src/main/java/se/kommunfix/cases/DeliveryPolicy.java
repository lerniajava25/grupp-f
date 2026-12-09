package se.kommunfix.cases;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * When automatic delivery attempts happen: the first one at once, then one after each pause in
 * {@code kommunfix.delivery.pauses}. With N pauses a case gets N + 1 attempts; after the last
 * failed one it needs a person (NEEDS_ATTENTION). Pure logic, no Spring.
 */
final class DeliveryPolicy {

    private final List<Duration> pauses;

    DeliveryPolicy(List<Duration> pauses) {
        for (Duration pause : pauses) {
            if (pause.isNegative()) {
                throw new IllegalArgumentException("A delivery pause cannot be negative.");
            }
        }
        this.pauses = List.copyOf(pauses);
    }

    /** Attempts a case gets in total. */
    int maxAttempts() {
        return pauses.size() + 1;
    }

    /**
     * When the attempt after a failed one is due.
     *
     * @param attemptsStarted attempts begun so far, including the one that just failed (at least 1)
     * @return the due time, or empty if that was the last attempt
     */
    Optional<Instant> nextAttemptAt(int attemptsStarted, Instant failedAt) {
        if (attemptsStarted < 1) {
            throw new IllegalArgumentException("No attempt has been started.");
        }
        if (attemptsStarted >= maxAttempts()) {
            return Optional.empty();
        }
        return Optional.of(failedAt.plus(pauses.get(attemptsStarted - 1)));
    }
}
