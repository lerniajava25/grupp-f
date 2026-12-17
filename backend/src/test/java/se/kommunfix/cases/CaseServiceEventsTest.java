package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityService;

/** {@link CaseService#events}: a case's history, oldest first. Repository mocked. */
class CaseServiceEventsTest {

    private static final String KEY = CaseKey.generate();

    private final CaseRepository repository = mock(CaseRepository.class);
    private final CaseService service =
            new CaseService(repository, mock(MunicipalityService.class));

    @Test
    void returnsTheHistoryOldestFirst() {
        Case stored =
                new Case(
                        "Klotter",
                        "Klotter på muren.",
                        Category.GRAFFITI,
                        59.3293,
                        18.0686,
                        UUID.randomUUID());
        stored.changeStatusTo(CaseStatus.SUBMITTED);
        stored.protectWithKeyHash(CaseKey.hash(KEY));
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(stored));

        List<CaseEventResponse> events = service.events(id, CaseProof.anonymous(List.of(KEY)));

        assertThat(events)
                .extracting(CaseEventResponse::status)
                .containsExactly(CaseStatus.DRAFT, CaseStatus.SUBMITTED);
        assertThat(events.get(0).occurredAt()).isEqualTo(stored.getCreatedAt());
    }

    @Test
    void anUnknownCaseIsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.events(id, CaseProof.anonymous(List.of(KEY))))
                .isInstanceOf(CaseNotFoundException.class);
    }
}
