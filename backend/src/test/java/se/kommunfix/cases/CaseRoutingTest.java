package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.municipality.MunicipalityService;
import se.kommunfix.road.Road;
import se.kommunfix.road.RoadLookup;
import se.kommunfix.road.RoadOwner;

/**
 * Who a new case goes to (docs/api-road-owners.md): a road case on a state road goes to
 * Trafikverket, everything else to the municipality. {@link CaseService} without Spring or a
 * database.
 */
class CaseRoutingTest {

    private static final double LATITUDE = 57.71681;
    private static final double LONGITUDE = 11.99719;

    private final CaseRepository repository = mock(CaseRepository.class);
    private final MunicipalityService municipalities = mock(MunicipalityService.class);
    private final RoadLookup roads = mock(RoadLookup.class);
    private final CaseService service = new CaseService(repository, municipalities, roads);
    private static final CaseProof ANONYMOUS = CaseProof.anonymous(List.of());

    CaseRoutingTest() {
        Municipality goteborg = mock(Municipality.class);
        when(goteborg.getCode()).thenReturn("1480");
        when(goteborg.getName()).thenReturn("Göteborg");
        when(goteborg.getContactEmail()).thenReturn("kommun-1480@kommunfix.example");
        when(municipalities.findAt(LATITUDE, LONGITUDE)).thenReturn(Optional.of(goteborg));
        when(repository.save(any(Case.class))).thenAnswer(call -> call.getArgument(0));
    }

    private void roadAtThePosition(RoadOwner owner, String roadNumber) {
        when(roads.findNear(LATITUDE, LONGITUDE))
                .thenReturn(Optional.of(new Road(owner, roadNumber)));
    }

    private static CreateCaseRequest request(Category category) {
        return new CreateCaseRequest(
                "Potthål",
                category.displayName(),
                "Ett djupt hål i körbanan.",
                LATITUDE,
                LONGITUDE,
                "00000000-0000-4000-8000-000000000001",
                new ReporterRequest("Anna", "Andersson", "anna.andersson@example.se", null, null));
    }

    private Case saved() {
        ArgumentCaptor<Case> saved = ArgumentCaptor.forClass(Case.class);
        verify(repository).save(saved.capture());
        return saved.getValue();
    }

    @ParameterizedTest
    @EnumSource(names = {"STREETS", "STREET_LIGHTING", "SIGNS", "SNOW"})
    void aRoadCaseOnAStateRoadGoesToTrafikverket(Category category) {
        roadAtThePosition(RoadOwner.STATE, "40");

        CaseResponse response = service.create(request(category), ANONYMOUS).response();

        assertThat(response.recipient())
                .isEqualTo(new RecipientResponse("Trafikverket", RoadOwner.STATE, "40"));
        assertThat(saved().getRoadOwner()).isEqualTo(RoadOwner.STATE);
        assertThat(saved().getRoadNumber()).isEqualTo("40");
        assertThat(saved().getRecipientName()).isEqualTo("Trafikverket");
        assertThat(saved().getRecipientAddress()).isEqualTo("trafikverket@kommunfix.example");
    }

    @ParameterizedTest
    @EnumSource(names = {"PARKS", "TREES", "GRAFFITI", "LITTER", "WATER", "OTHER"})
    void otherCategoriesGoToTheMunicipalityWithoutLookingForARoad(Category category) {
        roadAtThePosition(RoadOwner.STATE, "40");

        CaseResponse response = service.create(request(category), ANONYMOUS).response();

        assertThat(response.recipient()).isEqualTo(new RecipientResponse("Göteborg", null, null));
        assertThat(saved().getRoadOwner()).isNull();
        assertThat(saved().getRecipientAddress()).isEqualTo("kommun-1480@kommunfix.example");
        verify(roads, never()).findNear(anyDouble(), anyDouble());
    }

    @Test
    void aMunicipalRoadGoesToTheMunicipality() {
        roadAtThePosition(RoadOwner.MUNICIPAL, "574");

        CaseResponse response = service.create(request(Category.STREETS), ANONYMOUS).response();

        assertThat(response.recipient())
                .isEqualTo(new RecipientResponse("Göteborg", RoadOwner.MUNICIPAL, "574"));
        assertThat(saved().getRecipientAddress()).isEqualTo("kommun-1480@kommunfix.example");
    }

    @Test
    void aPrivateRoadGoesToTheMunicipalityAndIsRemembered() {
        roadAtThePosition(RoadOwner.PRIVATE, null);

        CaseResponse response = service.create(request(Category.SNOW), ANONYMOUS).response();

        assertThat(response.recipient())
                .isEqualTo(new RecipientResponse("Göteborg", RoadOwner.PRIVATE, null));
        assertThat(saved().getRoadOwner()).isEqualTo(RoadOwner.PRIVATE);
        assertThat(saved().getRecipientAddress()).isEqualTo("kommun-1480@kommunfix.example");
    }

    @Test
    void aRoadWithAnUnknownOwnerGoesToTheMunicipality() {
        roadAtThePosition(null, "40");

        CaseResponse response = service.create(request(Category.STREETS), ANONYMOUS).response();

        assertThat(response.recipient()).isEqualTo(new RecipientResponse("Göteborg", null, "40"));
        assertThat(saved().getRecipientAddress()).isEqualTo("kommun-1480@kommunfix.example");
    }

    @Test
    void noRoadWithin25MetresGoesToTheMunicipality() {
        when(roads.findNear(LATITUDE, LONGITUDE)).thenReturn(Optional.empty());

        CaseResponse response =
                service.create(request(Category.STREET_LIGHTING), ANONYMOUS).response();

        assertThat(response.recipient()).isEqualTo(new RecipientResponse("Göteborg", null, null));
        assertThat(saved().getRoadOwner()).isNull();
        assertThat(saved().getRoadNumber()).isNull();
    }

    @Test
    void theRecipientCanBeLookedUpBeforeACaseIsCreated() {
        roadAtThePosition(RoadOwner.STATE, "E20");

        assertThat(service.recipient(LATITUDE, LONGITUDE, Category.SIGNS))
                .isEqualTo(new RecipientResponse("Trafikverket", RoadOwner.STATE, "E20"));
        assertThat(service.recipient(LATITUDE, LONGITUDE, Category.PARKS))
                .isEqualTo(new RecipientResponse("Göteborg", null, null));
        verify(repository, never()).save(any());
    }

    @Test
    void theRoadCategoriesAreExactlyTheFour() {
        assertThat(CaseService.ROAD_CATEGORIES)
                .containsExactlyInAnyOrder(
                        Category.STREETS, Category.STREET_LIGHTING, Category.SIGNS, Category.SNOW);
    }
}
