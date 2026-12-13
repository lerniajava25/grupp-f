package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.municipality.MunicipalityResponse;
import se.kommunfix.municipality.MunicipalityService;

/**
 * {@link CaseService} without Spring or a database: the repository and the municipality lookup are
 * Mockito mocks.
 */
class CaseServiceTest {

    private static final String IMAGE_KEY = "00000000-0000-4000-8000-000000000001";
    private static final String KEY = CaseKey.generate();
    private static final CaseProof ANONYMOUS = CaseProof.anonymous(List.of());

    private final CaseRepository repository = mock(CaseRepository.class);
    private final MunicipalityService municipalities = mock(MunicipalityService.class);
    private final CaseService service = new CaseService(repository, municipalities);

    /** Göteborg is at the requests' position (57.7066, 11.9668). */
    private Municipality goteborgAtThePosition() {
        Municipality goteborg = mock(Municipality.class);
        when(goteborg.getCode()).thenReturn("1480");
        when(goteborg.getName()).thenReturn("Göteborg");
        when(municipalities.findAt(57.7066, 11.9668)).thenReturn(Optional.of(goteborg));
        return goteborg;
    }

    private static CreateCaseRequest request(String category) {
        return new CreateCaseRequest(
                "Trasig gatlykta",
                category,
                "Lyktan vid gångvägen lyser inte.",
                57.7066,
                11.9668,
                IMAGE_KEY,
                new ReporterRequest("Anna", "Andersson", "anna.andersson@example.se", null, null));
    }

    @Test
    void createSavesANewDraftCaseAndReturnsIt() {
        Municipality goteborg = goteborgAtThePosition();
        when(repository.save(any(Case.class))).thenAnswer(call -> call.getArgument(0));
        Instant before = Instant.now();

        CaseResponse response = service.create(request("Gatubelysning"), ANONYMOUS).response();

        ArgumentCaptor<Case> saved = ArgumentCaptor.forClass(Case.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getCategory()).isEqualTo(Category.STREET_LIGHTING);
        assertThat(saved.getValue().getImageKey()).isEqualTo(UUID.fromString(IMAGE_KEY));
        assertThat(saved.getValue().getMunicipality()).isSameAs(goteborg);

        assertThat(response.title()).isEqualTo("Trasig gatlykta");
        assertThat(response.category()).isEqualTo(Category.STREET_LIGHTING);
        assertThat(response.description()).isEqualTo("Lyktan vid gångvägen lyser inte.");
        assertThat(response.latitude()).isEqualTo(57.7066);
        assertThat(response.longitude()).isEqualTo(11.9668);
        assertThat(response.imageKey()).isEqualTo(UUID.fromString(IMAGE_KEY));
        assertThat(response.status()).isEqualTo(CaseStatus.DRAFT);
        assertThat(response.createdAt()).isBetween(before.minusMillis(1), Instant.now());
        assertThat(response.municipality()).isEqualTo(new MunicipalityResponse("1480", "Göteborg"));
    }

    @Test
    void unknownCategoryIsRejectedAndNothingIsSaved() {
        goteborgAtThePosition();

        assertThatThrownBy(() -> service.create(request("Rymdskrot"), ANONYMOUS))
                .isInstanceOf(UnknownCategoryException.class);

        verify(repository, never()).save(any(Case.class));
    }

    @Test
    void aPositionInNoMunicipalityIsRejectedAndNothingIsSaved() {
        when(municipalities.findAt(57.7066, 11.9668)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(request("Gatubelysning"), ANONYMOUS))
                .isInstanceOf(PositionOutsideMunicipalityException.class)
                .extracting(e -> ((PositionOutsideMunicipalityException) e).fields())
                .isEqualTo(List.of("latitude", "longitude"));

        verify(repository, never()).save(any(Case.class));
    }

    @Test
    void anUnknownCategoryInNoMunicipalityNamesAllThreeFields() {
        when(municipalities.findAt(57.7066, 11.9668)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(request("Rymdskrot"), ANONYMOUS))
                .isInstanceOf(PositionOutsideMunicipalityException.class)
                .extracting(e -> ((PositionOutsideMunicipalityException) e).fields())
                .isEqualTo(List.of("category", "latitude", "longitude"));
    }

    @Test
    void getReturnsTheStoredCase() {
        Case stored =
                new Case(
                        "Klotter",
                        "Klotter på muren.",
                        Category.GRAFFITI,
                        59.3293,
                        18.0686,
                        UUID.fromString(IMAGE_KEY));
        stored.protectWithKeyHash(CaseKey.hash(KEY));
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(stored));

        CaseResponse response = service.get(id, CaseProof.anonymous(List.of(KEY)));

        assertThat(response.title()).isEqualTo("Klotter");
        assertThat(response.category()).isEqualTo(Category.GRAFFITI);
        assertThat(response.status()).isEqualTo(CaseStatus.DRAFT);
        assertThat(response.createdAt()).isEqualTo(stored.getCreatedAt());
    }

    @Test
    void getOfAnUnknownIdThrowsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(id, CaseProof.anonymous(List.of(KEY))))
                .isInstanceOf(CaseNotFoundException.class);
    }
}
