package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import se.kommunfix.ai.Category;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseSender;

/**
 * What this proves: when two people approve the same case at the same moment, the case is sent
 * once, not twice.
 *
 * <p>How: request A starts sending and is held inside the sender. Request B for the same case then
 * starts. The test waits until PostgreSQL itself reports that B is waiting for A's row lock. Then A
 * is let go. A must end with SENT, B must be refused (the case is no longer a DRAFT), and the
 * sender must have been called exactly once. Without the lock in {@link
 * CaseRepository#findLockedById}, B never waits and the wait below times out.
 *
 * <p>No fixed sleeps: every wait is for a condition, with generous time limits for slow CI.
 */
@SpringBootTest
class CaseSubmissionConcurrencyTest {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    /** Holds every delivery until {@link #release} is opened, and counts the calls. */
    static final class BlockingSender implements CaseSender {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public void send(CaseMessage message) {
            calls.incrementAndGet();
            entered.countDown();
            try {
                if (!release.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test never released the sender");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    @TestConfiguration
    static class Senders {
        @Bean
        @Primary
        BlockingSender blockingSender() {
            return new BlockingSender();
        }
    }

    @Autowired private CaseSubmissionService service;
    @Autowired private CaseRepository repository;
    @Autowired private BlockingSender sender;
    @Autowired private JdbcTemplate jdbc;

    /** Connections that PostgreSQL reports as waiting for a lock held by another transaction. */
    private int transactionsWaitingForALock() {
        Integer waiting =
                jdbc.queryForObject(
                        "select count(*) from pg_stat_activity"
                                + " where wait_event_type = 'Lock' and datname = current_database()",
                        Integer.class);
        return waiting == null ? 0 : waiting;
    }

    @Test
    void twoSimultaneousSubmitsSendTheCaseOnce() throws Exception {
        UUID id =
                repository
                        .save(
                                new Case(
                                        "Trasig gatlykta",
                                        "Lyktan lyser inte.",
                                        Category.STREET_LIGHTING,
                                        57.7066,
                                        11.9668,
                                        UUID.randomUUID()))
                        .getId();
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<CaseResponse> first = threads.submit(() -> service.submit(id));
            assertThat(sender.entered.await(PATIENCE.toSeconds(), TimeUnit.SECONDS))
                    .as("request A reached the sender")
                    .isTrue();

            Future<CaseResponse> second = threads.submit(() -> service.submit(id));
            await("request B waits for A's row lock")
                    .atMost(PATIENCE)
                    .pollInterval(Duration.ofMillis(100))
                    .until(() -> transactionsWaitingForALock() >= 1);

            sender.release.countDown();

            assertThat(first.get(PATIENCE.toSeconds(), TimeUnit.SECONDS).status())
                    .isEqualTo(CaseStatus.SENT);
            ExecutionException refused =
                    assertThrows(
                            ExecutionException.class,
                            () -> second.get(PATIENCE.toSeconds(), TimeUnit.SECONDS));
            assertThat(refused.getCause()).isInstanceOf(IllegalStatusChangeException.class);
            assertThat(sender.calls.get()).isEqualTo(1);
        } finally {
            sender.release.countDown();
            threads.shutdownNow();
        }
    }
}
