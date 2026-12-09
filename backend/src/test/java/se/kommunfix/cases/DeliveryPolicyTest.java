package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** When the next automatic delivery attempt happens, and when to give up. No Spring. */
class DeliveryPolicyTest {

    private static final List<Duration> PAUSES =
            List.of(
                    Duration.ofMinutes(1),
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(30),
                    Duration.ofHours(2));
    private static final Instant FAILED_AT = Instant.parse("2026-12-09T10:00:00Z");

    private final DeliveryPolicy policy = new DeliveryPolicy(PAUSES);

    @Test
    void fourPausesGiveFiveAttemptsInTotal() {
        assertThat(policy.maxAttempts()).isEqualTo(5);
    }

    @Test
    void eachFailedAttemptIsFollowedByTheNextPause() {
        assertThat(policy.nextAttemptAt(1, FAILED_AT)).contains(FAILED_AT.plusSeconds(60));
        assertThat(policy.nextAttemptAt(2, FAILED_AT)).contains(FAILED_AT.plusSeconds(5 * 60));
        assertThat(policy.nextAttemptAt(3, FAILED_AT)).contains(FAILED_AT.plusSeconds(30 * 60));
        assertThat(policy.nextAttemptAt(4, FAILED_AT)).contains(FAILED_AT.plusSeconds(2 * 3600));
    }

    @Test
    void afterTheLastAttemptThereIsNoNextOne() {
        assertThat(policy.nextAttemptAt(5, FAILED_AT)).isEmpty();
        assertThat(policy.nextAttemptAt(6, FAILED_AT)).isEmpty();
    }

    @Test
    void zeroPausesAreAllowedForTests() {
        DeliveryPolicy immediate = new DeliveryPolicy(List.of(Duration.ZERO, Duration.ZERO));

        assertThat(immediate.maxAttempts()).isEqualTo(3);
        assertThat(immediate.nextAttemptAt(1, FAILED_AT)).contains(FAILED_AT);
    }

    @Test
    void aNegativePauseIsRefused() {
        assertThatThrownBy(() -> new DeliveryPolicy(List.of(Duration.ofSeconds(-1))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noAttemptStartedHasNoFailureToFollow() {
        assertThatThrownBy(() -> policy.nextAttemptAt(0, FAILED_AT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
