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

/**
 * {@link CaseDeliveryService} without Spring or a database: the repository is a mock that returns
 * the stored case while it is waiting for delivery, and transactions are no-ops. The real queries,
 * locks and two-instance behaviour are tested in CaseDeliveryRepositoryTest and
 * CaseDeliveryConcurrencyTest.
 */
@ExtendWith(OutputCaptureExtension.class)
class CaseDeliveryServiceTest {

    /** Records what it is asked to send; fails while {@code failing} is true. */
    static final class RecordingSender implements CaseSender {
        final List<CaseMessage> sent = new ArrayList<>();
        boolean failing;

        @Override
        public void send(CaseMessage message) {
            sent.add(message);
            if (failing) {
                throw new DeliveryFailedException("test failure");
            }
        }
    }

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    private static final Duration LEASE = Duration.ofMinutes(10);
    private static final List<Duration> PAUSES =
            List.of(
                    Duration.ofMinutes(1),
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(30),
                    Duration.ofHours(2));

    private final CaseRepository repository = mock(CaseRepository.class);
    private final RecordingSender sender = new RecordingSender();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private Case stored;

    private static Municipality municipality(String code) {
        Municipality municipality = mock(Municipality.class);
        when(municipality.getCode()).thenReturn(code);
        when(municipality.getContactEmail()).thenReturn("kommun-" + code + "@kommunfix.example");
        return municipality;
    }

    private CaseDeliveryService serviceWith(CaseSender caseSender, List<Duration> pauses) {
        return new CaseDeliveryService(
                repository,
                caseSender,
                new DeliveryPolicy(pauses),
                new DeliveryProperties(pauses, LEASE, 20, Duration.ofSeconds(30)),
                clock,
                TransactionOperations.withoutTransaction());
    }

    private CaseDeliveryService service() {
        return serviceWith(sender, PAUSES);
    }

    @BeforeEach
    void storeASubmittedCase() {
        stored =
                new Case(
                        "Anna Anderssons gatlykta",
                        "Lyktan utanför Storgatan 1 lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.fromString("00000000-0000-4000-8000-000000000001"),
                        municipality("1480"));
        ReflectionTestUtils.setField(stored, "id", UUID.randomUUID());
        stored.changeStatusTo(CaseStatus.SUBMITTED);
        when(repository.findDueForDelivery(any(), any()))
                .thenAnswer(call -> stored.isWaitingForDelivery() ? List.of(stored) : List.of());
        when(repository.findLockedById(stored.getId())).thenReturn(Optional.of(stored));
    }

    private List<CaseStatus> history() {
        return stored.getEvents().stream().map(CaseEvent::getStatus).toList();
    }

    // ---------------------------------------------------------------- delivered

    @Test
    void aDueCaseIsSentAndMarkedSent() {
        int handled = service().deliverDueCases();

        assertThat(handled).isEqualTo(1);
        assertThat(stored.getStatus()).isEqualTo(CaseStatus.SENT);
        assertThat(history())
                .containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED, CaseStatus.SENT);
        assertThat(sender.sent).hasSize(1);
        assertThat(stored.getAttemptsStarted()).isEqualTo(1);
        assertThat(stored.getNextAttemptAt()).isNull();
    }

    @Test
    void theMessageCarriesTheCaseWithItsSwedishCategoryName() {
        service().deliverDueCases();

        CaseMessage message = sender.sent.get(0);
        assertThat(message.caseId()).isEqualTo(stored.getId());
        assertThat(message.recipient()).isEqualTo("kommun-1480@kommunfix.example");
        assertThat(message.title()).isEqualTo("Anna Anderssons gatlykta");
        assertThat(message.category()).isEqualTo("Gatubelysning");
        assertThat(message.description()).isEqualTo("Lyktan utanför Storgatan 1 lyser inte.");
        assertThat(message.latitude()).isEqualTo(57.7066);
        assertThat(message.longitude()).isEqualTo(11.9668);
        assertThat(message.imageKey()).isEqualTo(stored.getImageKey());
        assertThat(message.createdAt()).isEqualTo(stored.getCreatedAt());
    }

    @Test
    void whileSendingTheCaseIsHeldForTheLease() {
        List<Instant> dueWhileSending = new ArrayList<>();
        serviceWith(message -> dueWhileSending.add(stored.getNextAttemptAt()), PAUSES)
                .deliverDueCases();

        assertThat(dueWhileSending).containsExactly(NOW.plus(LEASE));
    }

    @Test
    void nothingDueMeansNothingIsSent() {
        stored.changeStatusTo(CaseStatus.SENT);

        assertThat(service().deliverDueCases()).isZero();
        assertThat(sender.sent).isEmpty();
    }

    // ---------------------------------------------------------------- failed, retried

    @Test
    void aFailedAttemptMarksTheCaseDeliveryFailedAndBooksTheNextAfterThePause() {
        sender.failing = true;

        service().deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT, CaseStatus.SUBMITTED, CaseStatus.DELIVERY_FAILED);
        assertThat(stored.getNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    }

    @Test
    void anyExceptionFromTheSenderCountsAsAFailedDelivery() {
        serviceWith(
                        message -> {
                            throw new IllegalStateException("mail server down");
                        },
                        PAUSES)
                .deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void aFailedDeliveryIsLoggedWithTheIdButWithoutTheContent(CapturedOutput output) {
        sender.failing = true;

        service().deliverDueCases();

        assertThat(output)
                .contains(String.valueOf(stored.getId()))
                .contains("DeliveryFailedException")
                .doesNotContain("Anna")
                .doesNotContain("Storgatan");
    }

    @Test
    void aRetryThatSucceedsMarksTheCaseSent() {
        sender.failing = true;
        CaseDeliveryService service = serviceWith(sender, List.of(Duration.ZERO));
        service.deliverDueCases();
        sender.failing = false;

        service.deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.SENT);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.SENT);
    }

    // ---------------------------------------------------------------- needs attention

    @Test
    void whenTheLastAttemptFailsTheCaseNeedsAttentionWithOneErrorLine(CapturedOutput output) {
        sender.failing = true;
        CaseDeliveryService service =
                serviceWith(
                        sender,
                        List.of(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO));

        for (int run = 0; run < 7; run++) {
            service.deliverDueCases();
        }

        assertThat(sender.sent).hasSize(5);
        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(stored.getNextAttemptAt()).isNull();
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.NEEDS_ATTENTION);
        List<String> errorLines =
                output.getAll().lines().filter(line -> line.contains(" ERROR ")).toList();
        assertThat(errorLines).hasSize(1);
        assertThat(errorLines.get(0))
                .contains(String.valueOf(stored.getId()))
                .doesNotContain("Anna")
                .doesNotContain("Storgatan");
    }

    @Test
    void aCaseWhoseAttemptsAllStartedButNeverReportedBackNeedsAttentionUnsent() {
        for (int attempt = 0; attempt < 5; attempt++) {
            stored.startAttempt(NOW.minusSeconds(1));
        }

        assertThat(service().deliverDueCases()).isZero();

        assertThat(sender.sent).isEmpty();
        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT, CaseStatus.SUBMITTED, CaseStatus.NEEDS_ATTENTION);
    }

    @Test
    void aCaseWithoutAMunicipalityNeedsAttentionUnsentWithOneErrorLine(CapturedOutput output) {
        Case nowhere =
                new Case(
                        "Anna Anderssons brygga",
                        "Bryggan vid Storgatan 1 är trasig.",
                        Category.OTHER,
                        63.825847,
                        20.263035,
                        UUID.randomUUID());
        ReflectionTestUtils.setField(nowhere, "id", UUID.randomUUID());
        nowhere.changeStatusTo(CaseStatus.SUBMITTED);
        when(repository.findDueForDelivery(any(), any())).thenReturn(List.of(nowhere));

        assertThat(service().deliverDueCases()).isZero();

        assertThat(sender.sent).isEmpty();
        assertThat(nowhere.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(nowhere.getNextAttemptAt()).isNull();
        assertThat(nowhere.getAttemptsStarted()).isZero();
        List<String> errorLines =
                output.getAll().lines().filter(line -> line.contains(" ERROR ")).toList();
        assertThat(errorLines).hasSize(1);
        assertThat(errorLines.get(0))
                .contains(String.valueOf(nowhere.getId()))
                .contains("no municipality")
                .doesNotContain("Anna")
                .doesNotContain("63.825847");
    }

    // ---------------------------------------------------------------- robustness

    @Test
    void aResultIsDroppedIfAnotherWorkerTookTheCaseOverMeanwhile(CapturedOutput output) {
        CaseDeliveryService service =
                serviceWith(message -> stored.startAttempt(NOW.plus(LEASE)), PAUSES);

        service.deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.SUBMITTED);
        assertThat(history()).containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED);
        assertThat(output).contains(String.valueOf(stored.getId()));
    }

    @Test
    void aCaseWhoseResultCannotBeSavedDoesNotStopTheOthers(CapturedOutput output) {
        Case other =
                new Case(
                        "Klotter",
                        "Klotter på muren.",
                        Category.GRAFFITI,
                        59.3293,
                        18.0686,
                        UUID.randomUUID(),
                        municipality("0180"));
        ReflectionTestUtils.setField(other, "id", UUID.randomUUID());
        other.changeStatusTo(CaseStatus.SUBMITTED);
        when(repository.findDueForDelivery(any(), any())).thenReturn(List.of(stored, other));
        when(repository.findLockedById(stored.getId()))
                .thenThrow(new IllegalStateException("database went away: Storgatan"));
        when(repository.findLockedById(other.getId())).thenReturn(Optional.of(other));

        int handled = service().deliverDueCases();

        assertThat(handled).isEqualTo(2);
        assertThat(other.getStatus()).isEqualTo(CaseStatus.SENT);
        assertThat(output)
                .contains(String.valueOf(stored.getId()))
                .contains("IllegalStateException")
                .doesNotContain("Storgatan");
    }
}
