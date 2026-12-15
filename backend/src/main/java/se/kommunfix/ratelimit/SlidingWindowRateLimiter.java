package se.kommunfix.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Counts each client's requests in a sliding window, in memory. A refused request is not counted,
 * so it never makes the wait longer. Clients with no request in the last window are forgotten, so
 * the memory used stays bounded by the clients of one window. Per instance: with two backend
 * instances each one counts on its own.
 */
final class SlidingWindowRateLimiter {

    private final Duration window;
    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Instant>> requests = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> lastSweep;

    SlidingWindowRateLimiter(Duration window, Clock clock) {
        this.window = window;
        this.clock = clock;
        this.lastSweep = new AtomicReference<>(clock.instant());
    }

    /**
     * Counts one request from {@code client} if it has fewer than {@code limit} in the window.
     *
     * @return empty if the request is allowed, otherwise how long until it would be
     */
    Optional<Duration> acquire(String client, int limit) {
        Instant now = clock.instant();
        forgetIdleClients(now);
        Instant cutoff = now.minus(window);
        Duration[] wait = new Duration[1];
        requests.compute(
                client,
                (key, times) -> {
                    Deque<Instant> recent = times == null ? new ArrayDeque<>() : times;
                    while (!recent.isEmpty() && !recent.peekFirst().isAfter(cutoff)) {
                        recent.pollFirst();
                    }
                    if (recent.size() < limit) {
                        recent.addLast(now);
                    } else {
                        wait[0] = Duration.between(now, recent.peekFirst().plus(window));
                    }
                    return recent;
                });
        return Optional.ofNullable(wait[0]);
    }

    /** How many clients are remembered (for tests). */
    int trackedClients() {
        return requests.size();
    }

    /** At most once per window: drops the clients whose last request is older than the window. */
    private void forgetIdleClients(Instant now) {
        Instant last = lastSweep.get();
        if (now.isBefore(last.plus(window)) || !lastSweep.compareAndSet(last, now)) {
            return;
        }
        Instant cutoff = now.minus(window);
        for (String client : requests.keySet()) {
            requests.computeIfPresent(
                    client,
                    (key, times) ->
                            times.isEmpty() || !times.peekLast().isAfter(cutoff) ? null : times);
        }
    }
}
