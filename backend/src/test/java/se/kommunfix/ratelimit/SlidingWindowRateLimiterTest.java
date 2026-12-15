package se.kommunfix.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class SlidingWindowRateLimiterTest {

    private final MutableClock clock = new MutableClock();
    private final SlidingWindowRateLimiter limiter =
            new SlidingWindowRateLimiter(Duration.ofMinutes(1), clock);

    @Test
    void allowsUpToTheLimitWithinTheWindowThenSaysHowLongToWait() {
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.acquire("a", 3)).as("request %d", i + 1).isEmpty();
        }
        assertThat(limiter.acquire("a", 3)).contains(Duration.ofMinutes(1));
    }

    @Test
    void theWindowSlides() {
        limiter.acquire("a", 2);
        clock.advance(Duration.ofSeconds(30));
        limiter.acquire("a", 2);
        clock.advance(Duration.ofSeconds(15));

        assertThat(limiter.acquire("a", 2)).contains(Duration.ofSeconds(15));
        clock.advance(Duration.ofSeconds(15));
        assertThat(limiter.acquire("a", 2)).as("the first request is a minute old").isEmpty();
        assertThat(limiter.acquire("a", 2)).contains(Duration.ofSeconds(30));
    }

    @Test
    void clientsAreCountedSeparately() {
        assertThat(limiter.acquire("a", 1)).isEmpty();
        assertThat(limiter.acquire("a", 1)).isPresent();
        assertThat(limiter.acquire("b", 1)).isEmpty();
    }

    @Test
    void refusedRequestsDoNotProlongTheWait() {
        limiter.acquire("a", 1);
        for (int i = 0; i < 10; i++) {
            clock.advance(Duration.ofSeconds(5));
            assertThat(limiter.acquire("a", 1)).isPresent();
        }
        clock.advance(Duration.ofSeconds(10));
        assertThat(limiter.acquire("a", 1)).isEmpty();
    }

    @Test
    void forgetsClientsWhoseRequestsAreAllOlderThanTheWindow() {
        limiter.acquire("a", 5);
        limiter.acquire("b", 5);
        assertThat(limiter.trackedClients()).isEqualTo(2);

        clock.advance(Duration.ofMinutes(2));
        limiter.acquire("c", 5);
        assertThat(limiter.trackedClients()).isEqualTo(1);
    }
}
