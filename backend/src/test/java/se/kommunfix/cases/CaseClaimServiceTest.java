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

/** {@link CaseService#claim} without Spring or a database (the repository is a mock). */
class CaseClaimServiceTest {

    private static final String KEY = CaseKey.generate();

    private final CaseRepository repository = mock(CaseRepository.class);
    private final CaseService service =
            new CaseService(repository, mock(MunicipalityService.class));

    private Case stored(UUID id) {
        Case reported =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID());
        reported.protectWithKeyHash(CaseKey.hash(KEY));
        when(repository.findLockedById(id)).thenReturn(Optional.of(reported));
        return reported;
    }

    @Test
    void theKeyHolderBecomesTheOwnerAndTheKeyIsCleared() {
        UUID id = UUID.randomUUID();
        Case reported = stored(id);
        UUID account = UUID.randomUUID();

        CaseResponse response =
                service.claim(id, CaseProof.citizen(account, List.of("other", KEY)));

        assertThat(response.title()).isEqualTo("Trasig gatlykta");
        assertThat(reported.getOwnerId()).isEqualTo(account);
        assertThat(reported.keyHash()).isNull();
    }

    @Test
    void aWrongKeyIsNotFound() {
        UUID id = UUID.randomUUID();
        Case reported = stored(id);

        assertThatThrownBy(() ->
                        service.claim(
                                id,
                                CaseProof.citizen(UUID.randomUUID(), List.of(CaseKey.generate()))))
                .isInstanceOf(CaseNotFoundException.class);
        assertThat(reported.getOwnerId()).isNull();
    }

    @Test
    void aMissingKeyIsNotFound() {
        UUID id = UUID.randomUUID();
        stored(id);

        assertThatThrownBy(() -> service.claim(id, CaseProof.citizen(UUID.randomUUID(), List.of())))
                .isInstanceOf(CaseNotFoundException.class);
    }

    @Test
    void anUnknownCaseIsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findLockedById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(
                        () -> service.claim(id, CaseProof.citizen(UUID.randomUUID(), List.of(KEY))))
                .isInstanceOf(CaseNotFoundException.class);
    }

    @Test
    void aCaseTheCallerAlreadyOwnsIsAConflict() {
        UUID id = UUID.randomUUID();
        Case reported = stored(id);
        UUID account = UUID.randomUUID();
        service.claim(id, CaseProof.citizen(account, List.of(KEY)));

        assertThatThrownBy(() -> service.claim(id, CaseProof.citizen(account, List.of(KEY))))
                .isInstanceOf(CaseAlreadyOwnedException.class);
        assertThat(reported.getOwnerId()).isEqualTo(account);
    }

    @Test
    void aCaseAnotherAccountOwnsIsNotFoundSoItsExistenceDoesNotLeak() {
        UUID id = UUID.randomUUID();
        Case reported = stored(id);
        UUID owner = UUID.randomUUID();
        service.claim(id, CaseProof.citizen(owner, List.of(KEY)));

        assertThatThrownBy(
                        () -> service.claim(id, CaseProof.citizen(UUID.randomUUID(), List.of(KEY))))
                .isInstanceOf(CaseNotFoundException.class);
        assertThat(reported.getOwnerId()).isEqualTo(owner);
    }

    @Test
    void onlyACitizenMayClaim() {
        UUID id = UUID.randomUUID();
        stored(id);

        assertThatThrownBy(() -> service.claim(id, CaseProof.anonymous(List.of(KEY))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
