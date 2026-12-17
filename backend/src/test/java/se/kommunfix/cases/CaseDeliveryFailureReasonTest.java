package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.notification.CaseSender;
import se.kommunfix.notification.DeliveryFailedException;
import se.kommunfix.notification.DeliveryFailure;
import se.kommunfix.notification.PermanentDeliveryFailureException;

/**
 * The delivery stores why a case failed, as a short code for staff ("Senaste fel"). Same set-up as
 * CaseDeliveryServiceTest: a mock repository, no transactions.
 */
class CaseDeliveryFailureReasonTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    private static final List<Duration> PAUSES =
            List.of(
                    Duration.ofMinutes(1),
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(30),
                    Duration.ofHours(2));

    private final CaseRepository repository = mock(CaseRepository.class);
    private Case stored;

    private CaseDeliveryService serviceWith(CaseSender sender) {
        return new CaseDeliveryService(
                repository,
                sender,
                new DeliveryPolicy(PAUSES),
                new DeliveryProperties(PAUSES, Duration.ofMinutes(10), 20, Duration.ofSeconds(30)),
                Clock.fixed(NOW, ZoneOffset.UTC),
                TransactionOperations.withoutTransaction());
    }

    private void store(boolean withMunicipality) {
        Municipality municipality = null;
        if (withMunicipality) {
            municipality = mock(Municipality.class);
            when(municipality.getContactEmail()).thenReturn("kommun-1480@kommunfix.example");
            when(municipality.getName()).thenReturn("Göteborg");
        }
        stored =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.fromString("00000000-0000-4000-8000-000000000001"),
                        municipality);
        ReflectionTestUtils.setField(stored, "id", UUID.randomUUID());
        stored.changeStatusTo(CaseStatus.SUBMITTED);
        when(repository.findDueForDelivery(any(), any()))
                .thenAnswer(call -> stored.isWaitingForDelivery() ? List.of(stored) : List.of());
        when(repository.findLockedById(stored.getId())).thenReturn(Optional.of(stored));
    }

    private static CaseSender failingWith(RuntimeException failure) {
        return message -> {
            throw failure;
        };
    }

    @Test
    void anAddressTheRecipientRejectsIsStoredAsRecipientRejected() {
        store(true);

        serviceWith(
                        failingWith(
                                new PermanentDeliveryFailureException(
                                        "refused", DeliveryFailure.RECIPIENT_REJECTED)))
                .deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(stored.getLastFailure()).isEqualTo(FailureReason.RECIPIENT_REJECTED);
    }

    @Test
    void aMissingImageIsStoredAsImageMissing() {
        store(true);

        serviceWith(
                        failingWith(
                                new PermanentDeliveryFailureException(
                                        "no image", DeliveryFailure.IMAGE_MISSING)))
                .deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(stored.getLastFailure()).isEqualTo(FailureReason.IMAGE_MISSING);
    }

    @Test
    void anotherPermanentErrorIsStoredAsDeliveryRejected() {
        store(true);

        serviceWith(failingWith(new PermanentDeliveryFailureException("SMTP 554")))
                .deliverDueCases();

        assertThat(stored.getLastFailure()).isEqualTo(FailureReason.DELIVERY_REJECTED);
    }

    @Test
    void aFailedAttemptWithMoreToComeIsATemporaryError() {
        store(true);

        serviceWith(failingWith(new DeliveryFailedException("not now"))).deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(stored.getLastFailure()).isEqualTo(FailureReason.TEMPORARY_ERROR);
    }

    @Test
    void anUnexpectedExceptionIsATemporaryErrorTooAndItsTextIsNeverStored() {
        store(true);

        serviceWith(failingWith(new IllegalStateException("550 anna@example.se unknown")))
                .deliverDueCases();

        assertThat(stored.getLastFailure()).isEqualTo(FailureReason.TEMPORARY_ERROR);
    }

    @Test
    void afterTheLastAttemptTheReasonIsAttemptsExhausted() {
        store(true);
        CaseDeliveryService service = serviceWith(failingWith(new DeliveryFailedException("x")));

        for (int attempt = 0; attempt < 5; attempt++) {
            ReflectionTestUtils.setField(stored, "nextAttemptAt", NOW);
            service.deliverDueCases();
        }

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(stored.getLastFailure()).isEqualTo(FailureReason.ATTEMPTS_EXHAUSTED);
    }

    @Test
    void aCaseWithoutAMunicipalityIsStoredAsNoMunicipality() {
        store(false);

        serviceWith(message -> {}).deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.NEEDS_ATTENTION);
        assertThat(stored.getLastFailure()).isEqualTo(FailureReason.NO_MUNICIPALITY);
    }

    @Test
    void aDeliveredCaseHasNoReason() {
        store(true);
        serviceWith(failingWith(new DeliveryFailedException("x"))).deliverDueCases();
        ReflectionTestUtils.setField(stored, "nextAttemptAt", NOW);

        serviceWith(message -> {}).deliverDueCases();

        assertThat(stored.getStatus()).isEqualTo(CaseStatus.SENT);
        assertThat(stored.getLastFailure()).isNull();
    }
}
