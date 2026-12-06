package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import se.kommunfix.ai.Category;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseSender;
import se.kommunfix.notification.DeliveryFailedException;

/** {@link CaseSubmissionService} without Spring or a database. */
@ExtendWith(OutputCaptureExtension.class)
class CaseSubmissionServiceTest {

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

    private final CaseRepository repository = mock(CaseRepository.class);
    private final RecordingSender sender = new RecordingSender();
    private final CaseSubmissionService service = new CaseSubmissionService(repository, sender);

    private final UUID id = UUID.randomUUID();
    private Case stored;

    @BeforeEach
    void storeADraft() {
        stored =
                new Case(
                        "Anna Anderssons gatlykta",
                        "Lyktan utanför Storgatan 1 lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.fromString("00000000-0000-4000-8000-000000000001"));
        when(repository.findLockedById(id)).thenReturn(Optional.of(stored));
    }

    private List<CaseStatus> history() {
        return stored.getEvents().stream().map(CaseEvent::getStatus).toList();
    }

    // ---------------------------------------------------------------- submit

    @Test
    void submitSendsTheCaseAndMarksItSent() {
        CaseResponse response = service.submit(id);

        assertThat(response.status()).isEqualTo(CaseStatus.SENT);
        assertThat(history())
                .containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED, CaseStatus.SENT);
        assertThat(sender.sent).hasSize(1);
    }

    @Test
    void theMessageCarriesTheCaseWithItsSwedishCategoryName() {
        service.submit(id);

        CaseMessage message = sender.sent.get(0);
        assertThat(message.caseId()).isEqualTo(stored.getId());
        assertThat(message.title()).isEqualTo("Anna Anderssons gatlykta");
        assertThat(message.category()).isEqualTo("Gatubelysning");
        assertThat(message.description()).isEqualTo("Lyktan utanför Storgatan 1 lyser inte.");
        assertThat(message.latitude()).isEqualTo(57.7066);
        assertThat(message.longitude()).isEqualTo(11.9668);
        assertThat(message.imageKey()).isEqualTo(stored.getImageKey());
        assertThat(message.createdAt()).isEqualTo(stored.getCreatedAt());
    }

    @Test
    void aFailedDeliveryOnSubmitMarksTheCaseDeliveryFailed() {
        sender.failing = true;

        CaseResponse response = service.submit(id);

        assertThat(response.status()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT, CaseStatus.SUBMITTED, CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void anyExceptionFromTheSenderCountsAsAFailedDelivery() {
        CaseSubmissionService withBrokenSender =
                new CaseSubmissionService(
                        repository,
                        message -> {
                            throw new IllegalStateException("mail server down");
                        });

        assertThat(withBrokenSender.submit(id).status()).isEqualTo(CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void aFailedDeliveryIsLoggedWithTheIdButWithoutTheContent(CapturedOutput output) {
        sender.failing = true;

        service.submit(id);

        assertThat(output)
                .contains(String.valueOf(stored.getId()))
                .contains("DeliveryFailedException")
                .doesNotContain("Anna")
                .doesNotContain("Storgatan");
    }

    @Test
    void aCaseThatIsNotADraftCannotBeSubmittedAndIsNotSentAgain() {
        service.submit(id);

        assertThatThrownBy(() -> service.submit(id))
                .isInstanceOf(IllegalStatusChangeException.class);
        assertThat(sender.sent).hasSize(1);
    }

    @Test
    void submitOfAnUnknownCaseIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(repository.findLockedById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.submit(unknown)).isInstanceOf(CaseNotFoundException.class);
    }

    // ---------------------------------------------------------------- retry

    @Test
    void aRetryThatSucceedsMarksTheCaseSent() {
        sender.failing = true;
        service.submit(id);
        sender.failing = false;

        CaseResponse response = service.retry(id);

        assertThat(response.status()).isEqualTo(CaseStatus.SENT);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.SENT);
    }

    @Test
    void aRetryThatFailsAgainAddsAnotherDeliveryFailedEvent() {
        sender.failing = true;
        service.submit(id);

        CaseResponse response = service.retry(id);

        assertThat(response.status()).isEqualTo(CaseStatus.DELIVERY_FAILED);
        assertThat(history())
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void afterThreeFailedAttemptsARetryIsRejectedAndNothingIsSent() {
        sender.failing = true;
        service.submit(id);
        service.retry(id);
        service.retry(id);
        assertThat(sender.sent).hasSize(Case.MAX_DELIVERY_ATTEMPTS);

        assertThatThrownBy(() -> service.retry(id))
                .isInstanceOf(DeliveryAttemptsExhaustedException.class);
        assertThat(sender.sent).hasSize(Case.MAX_DELIVERY_ATTEMPTS);
        assertThat(stored.getStatus()).isEqualTo(CaseStatus.DELIVERY_FAILED);
    }

    @Test
    void onlyAFailedCaseCanBeRetried() {
        assertThatThrownBy(() -> service.retry(id))
                .isInstanceOf(IllegalStatusChangeException.class);
        assertThat(sender.sent).isEmpty();
    }

    @Test
    void retryOfAnUnknownCaseIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(repository.findLockedById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.retry(unknown)).isInstanceOf(CaseNotFoundException.class);
    }
}
