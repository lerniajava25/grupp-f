package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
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
import org.springframework.transaction.support.TransactionTemplate;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityService;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseSender;

/**
 * What this proves: a submitted case is sent once, not twice, even when two delivery workers (two
 * backend instances) run at the same moment, and a worker never waits for a case another
 * transaction is holding.
 *
 * <p>How: the sender holds the delivery of the test's own case until {@link BlockingSender#release}
 * is opened (other due cases in the shared test database pass straight through). Worker A is held
 * there; worker B then runs to the end. B must not have sent the case. Then A is let go and the
 * case ends SENT, sent exactly once. In the second test another transaction locks the case's row; a
 * worker must finish without waiting and without sending it ({@code SKIP LOCKED}).
 *
 * <p>No fixed sleeps: every wait is for a condition, with generous time limits for slow CI.
 */
@SpringBootTest(properties = "kommunfix.delivery.batch-size=10000")
class CaseSubmissionConcurrencyTest {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    /** Holds the delivery of {@link #target} until {@link #release} opens, and counts its calls. */
    static final class BlockingSender implements CaseSender {
        volatile UUID target;
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public void send(CaseMessage message) {
            if (!message.caseId().equals(target)) {
                return;
            }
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

    @Autowired private CaseDeliveryService delivery;
    @Autowired private CaseSubmissionService submission;
    @Autowired private CaseRepository repository;
    @Autowired private BlockingSender sender;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MunicipalityService municipalities;

    private UUID submittedCase() {
        String key = CaseKey.generate();
        Case draft =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID(),
                        municipalities.findAt(57.7066, 11.9668).orElseThrow(),
                        new Reporter("Anna", "Andersson", "anna.andersson@example.se", null, null));
        draft.protectWithKeyHash(CaseKey.hash(key));
        // A case is submitted only by a reporter with a verified address.
        draft.markReporterVerified();
        UUID id = repository.save(draft).getId();
        submission.submit(id, CaseProof.anonymous(List.of(key)));
        return id;
    }

    private Case reload(UUID id) {
        return repository.findById(id).orElseThrow();
    }

    @Test
    void twoWorkersAtTheSameTimeSendTheCaseOnce() throws Exception {
        UUID id = submittedCase();
        sender.target = id;
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> workerA = threads.submit(delivery::deliverDueCases);
            assertThat(sender.entered.await(PATIENCE.toSeconds(), TimeUnit.SECONDS))
                    .as("worker A is sending the case")
                    .isTrue();

            threads.submit(delivery::deliverDueCases).get(PATIENCE.toSeconds(), TimeUnit.SECONDS);
            assertThat(sender.calls.get()).as("worker B did not send it").isEqualTo(1);

            sender.release.countDown();
            workerA.get(PATIENCE.toSeconds(), TimeUnit.SECONDS);

            assertThat(reload(id).getStatus()).isEqualTo(CaseStatus.SENT);
            assertThat(reload(id).getAttemptsStarted()).isEqualTo(1);
            assertThat(sender.calls.get()).isEqualTo(1);
        } finally {
            sender.release.countDown();
            threads.shutdownNow();
        }
    }

    @Test
    void aCaseLockedByAnotherTransactionIsSkippedWithoutWaiting() throws Exception {
        UUID id = submittedCase();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch unlock = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<?> holder =
                    threads.submit(() ->
                            transactions.executeWithoutResult(status -> {
                                jdbc.queryForList(
                                        "select id from cases where id = ?" + " for update", id);
                                locked.countDown();
                                awaitQuietly(unlock);
                            }));
            assertThat(locked.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isTrue();

            threads.submit(delivery::deliverDueCases).get(PATIENCE.toSeconds(), TimeUnit.SECONDS);

            unlock.countDown();
            holder.get(PATIENCE.toSeconds(), TimeUnit.SECONDS);
            Case skipped = reload(id);
            assertThat(skipped.getStatus()).isEqualTo(CaseStatus.SUBMITTED);
            assertThat(skipped.getAttemptsStarted()).isZero();
        } finally {
            unlock.countDown();
            threads.shutdownNow();
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            if (!latch.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)) {
                throw new IllegalStateException("test never released the lock");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
