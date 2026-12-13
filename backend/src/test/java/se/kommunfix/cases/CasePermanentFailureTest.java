package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseSender;
import se.kommunfix.notification.DeliveryFailedException;
import se.kommunfix.notification.PermanentDeliveryFailureException;

/**
 * A permanent delivery error (one that retrying cannot fix, e.g. an address the mail server
 * rejects) skips the remaining attempts: the case goes straight to NEEDS_ATTENTION
 * (docs/case-lifecycle.md). Also: the message names the municipality. Same set-up as
 * CaseDeliveryServiceTest, without Spring or a database.
 */
@ExtendWith(OutputCaptureExtension.class)
class CasePermanentFailureTest {

    /** Fails with the queued exceptions, one per call; delivers once the queue is empty. */
    static final class ScriptedSender implements CaseSender {
        final List<CaseMessage> sent = new ArrayList<>();
        final List<RuntimeException> failures = new ArrayList<>();

        @Override
        public void send(CaseMessage message) {
            sent.add(message);
            if (!failures.isEmpty()) {
                throw failures.remove(0);
            }
        }
    }

    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");
    private static final List<Duration> PAUSES =
            List.of(
                    Duration.ofMinutes(1),
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(30),
                    Duration.ofHours(2));

    private final CaseRepository repository = mock(CaseRepository.class);
    private final ScriptedSender sender = new ScriptedSender();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private Case stored;

    private CaseDeliveryService service() {
        return new CaseDeliveryService(
                repository,
                sender,
                new DeliveryPolicy(PAUSES),
                new DeliveryProperties(PAUSES, Duration.ofMinutes(10), 5, Duration.ofSeconds(30)),
                clock,
                TransactionOperations.withoutTransaction());
    }

    @BeforeEach
    void storeASubmittedCase() {
        Municipality goteborg = mock(Municipality.class);
        when(goteborg.getCode()).thenReturn("1480");
        when(goteborg.getName()).thenReturn("Göteborg");
        when(goteborg.getContactEmail()).thenReturn("kommun-1480@kommunfix.example");
        stored =
                new Case(
                        "Anna Anderssons gatlykta",
                        "Lyktan utanför Storgatan 1 lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.fromString("00000000-0000-4000-8000-000000000001"),
                        goteborg);
        ReflectionTestUtils.setField(stored, "id", UUID.randomUUID());
        stored.changeStatusTo(CaseStatus.SUBMITTED);
        when(repository.findDueForDelivery(any(), any()))
                .thenAnswer(call -> stored.isWaitingForDelivery() ? List.of(stored) : List.of());
        when(repository.findLockedById(stored.getId())).thenReturn(Optional.of(stored));
    }

    private List<CaseStatus> history() {
        return stored.getEvents().stream().map(CaseEvent::getStatus).toList();
    }

    @Test
    void theMessageNamesTheMunicipality() {
        service().deliverDueCases();

        assertThat(sender.sent.get(0).municipalityName()).isEqualTo("Göteborg");
    }

    @Test
    void aPermanentErrorOnTheFirstAttemptNeedsAttentionAtOnce(CapturedOutput output) {
        sender.failures.add(new PermanentDeliveryFailureException("Recipient rejected (550)"));

        service().deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.NEEDS_ATTENTION);
        assertThat(stored.getAttemptsStarted()).isEqualTo(1);
        assertThat(stored.getNextAttemptAt()).isNull();
        assertThat(output)
                .contains("ERROR")
                .contains(
                        "Case " + stored.getId() + " needs attention: delivery failed permanently")
                .doesNotContain("kommun-1480")
                .doesNotContain("Anna")
                .doesNotContain("Storgatan");
    }

    @Test
    void aCaseWithAPermanentErrorIsNeverTriedAgain() {
        sender.failures.add(new PermanentDeliveryFailureException("Recipient rejected (550)"));
        CaseDeliveryService service = service();

        service.deliverDueCases();
        int laterRun = service.deliverDueCases();

        assertThat(laterRun).isZero();
        assertThat(sender.sent).hasSize(1);
    }

    @Test
    void aPermanentErrorAfterATemporaryOneAlsoStopsTheRetries() {
        sender.failures.add(new DeliveryFailedException("Mail server down"));
        sender.failures.add(new PermanentDeliveryFailureException("Recipient rejected (550)"));
        CaseDeliveryService service = service();

        service.deliverDueCases();
        assertThat(stored.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        ReflectionTestUtils.setField(stored, "nextAttemptAt", NOW);
        service.deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.NEEDS_ATTENTION);
        assertThat(stored.getAttemptsStarted()).isEqualTo(2);
    }

    @Test
    void aTemporaryErrorStillBooksTheNextAttempt() {
        sender.failures.add(new DeliveryFailedException("Mail server down"));

        service().deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(stored.getNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    }
}
