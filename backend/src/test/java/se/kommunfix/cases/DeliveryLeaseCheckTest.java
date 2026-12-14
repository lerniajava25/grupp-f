package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseSender;

/**
 * All cases of one batch are claimed at once with the same lease and then sent one after another.
 * So the lease must cover the whole batch: batch-size × the sender's longest send must stay below
 * it, or a case could be claimed (and sent) a second time while the batch still runs. The
 * application refuses to start otherwise.
 */
class DeliveryLeaseCheckTest {

    private static final List<Duration> PAUSES = List.of(Duration.ofMinutes(1));

    private static CaseSender senderTakingAtMost(Duration maxSendTime) {
        return new CaseSender() {
            @Override
            public void send(CaseMessage message) {}

            @Override
            public Duration maxSendTime() {
                return maxSendTime;
            }
        };
    }

    private static CaseDeliveryService service(CaseSender sender, int batchSize, Duration lease) {
        return new CaseDeliveryService(
                mock(CaseRepository.class),
                sender,
                new DeliveryPolicy(PAUSES),
                new DeliveryProperties(PAUSES, lease, batchSize, Duration.ofSeconds(30)),
                Clock.systemUTC(),
                TransactionOperations.withoutTransaction());
    }

    @Test
    void fiveSendsOfAtMostOneMinuteFitInATenMinuteLease() {
        assertThatCode(() ->
                        service(
                                senderTakingAtMost(Duration.ofSeconds(60)),
                                5,
                                Duration.ofMinutes(10)))
                .doesNotThrowAnyException();
    }

    @Test
    void aBatchThatTakesAsLongAsTheLeaseIsRefused() {
        assertThatThrownBy(() ->
                        service(
                                senderTakingAtMost(Duration.ofSeconds(60)),
                                10,
                                Duration.ofMinutes(10)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("kommunfix.delivery.batch-size")
                .hasMessageContaining("kommunfix.delivery.lease");
    }

    @Test
    void aBatchThatTakesLongerThanTheLeaseIsRefused() {
        assertThatThrownBy(() ->
                        service(
                                senderTakingAtMost(Duration.ofSeconds(60)),
                                20,
                                Duration.ofMinutes(10)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aSenderThatNeverTalksToTheNetworkFitsAnyBatch() {
        CaseSender local = message -> {};

        assertThatCode(() -> service(local, 10_000, Duration.ofMinutes(10)))
                .doesNotThrowAnyException();
    }
}
