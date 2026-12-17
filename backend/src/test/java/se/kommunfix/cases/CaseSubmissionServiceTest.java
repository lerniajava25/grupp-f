package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;

/**
 * {@link CaseSubmissionService} without Spring or a database. Submit only approves; sending is
 * tested in {@link CaseDeliveryServiceTest}.
 */
class CaseSubmissionServiceTest {

    private final CaseRepository repository = mock(CaseRepository.class);
    private final CaseSubmissionService service = new CaseSubmissionService(repository);

    private final UUID id = UUID.randomUUID();
    private final String key = CaseKey.generate();
    private final CaseProof reporter = CaseProof.anonymous(List.of(key));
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
                        UUID.fromString("00000000-0000-4000-8000-000000000001"),
                        null,
                        new Reporter("Anna", "Andersson", "anna.andersson@example.se", null, null));
        stored.protectWithKeyHash(CaseKey.hash(key));
        stored.markReporterVerified();
        when(repository.findLockedById(id)).thenReturn(Optional.of(stored));
    }

    private List<CaseStatus> history() {
        return stored.getEvents().stream().map(CaseEvent::getStatus).toList();
    }

    @Test
    void submitMarksTheCaseSubmittedAndDueForDeliveryWithoutSendingIt() {
        CaseResponse response = service.submit(id, reporter);

        assertThat(response.status()).isEqualTo(CaseStatus.SUBMITTED);
        assertThat(history()).containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED);
        assertThat(stored.isWaitingForDelivery()).isTrue();
        assertThat(stored.getAttemptsStarted()).isZero();
    }

    @Test
    void aCaseThatIsNotADraftCannotBeSubmittedAgain() {
        service.submit(id, reporter);

        assertThatThrownBy(() -> service.submit(id, reporter))
                .isInstanceOf(IllegalStatusChangeException.class);
        assertThat(history()).containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED);
    }

    @Test
    void submitOfAnUnknownCaseIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(repository.findLockedById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.submit(unknown, reporter))
                .isInstanceOf(CaseNotFoundException.class);
    }
}
