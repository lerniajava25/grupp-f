package se.kommunfix.municipality;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** {@link MunicipalityService} without Spring or a database: the repository is a mock. */
class MunicipalityServiceTest {

    private final MunicipalityRepository repository = mock(MunicipalityRepository.class);
    private final MunicipalityService service = new MunicipalityService(repository);

    @Test
    void returnsCodeAndNameOfTheMunicipalityAtThePoint() {
        when(repository.findCovering(57.6953, 11.9922))
                .thenReturn(
                        Optional.of(
                                new Municipality(
                                        "1480", "Göteborg", "kommun-1480@kommunfix.example")));

        assertThat(service.lookup(57.6953, 11.9922))
                .isEqualTo(new MunicipalityResponse("1480", "Göteborg"));
    }

    @Test
    void aPointInSwedensAreaButInNoMunicipalityIsNotFound() {
        when(repository.findCovering(56.5, 19.5)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.lookup(56.5, 19.5))
                .isInstanceOf(MunicipalityNotFoundException.class);
    }

    /** Far from Sweden PostGIS cannot always convert the point, so the database is not asked. */
    @ParameterizedTest(name = "latitude {0}, longitude {1}")
    @CsvSource({"0, 105", "-90, 180", "90, -180", "54.8, 13", "69.2, 20", "60, 8.5", "60, 25.6"})
    void aPointOutsideSwedensAreaIsNotFoundWithoutAQuery(double latitude, double longitude) {
        assertThatThrownBy(() -> service.lookup(latitude, longitude))
                .isInstanceOf(MunicipalityNotFoundException.class);
        verifyNoInteractions(repository);
    }

    @ParameterizedTest(name = "latitude {0}, longitude {1}")
    @CsvSource({"54.9, 8.6", "69.1, 25.5", "54.9, 25.5", "69.1, 8.6"})
    void theCornersOfSwedensAreaAreSearched(double latitude, double longitude) {
        when(repository.findCovering(latitude, longitude)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.lookup(latitude, longitude))
                .isInstanceOf(MunicipalityNotFoundException.class);
        verify(repository).findCovering(latitude, longitude);
    }

    @Test
    void findAtGivesTheWholeMunicipalityAtThePoint() {
        Municipality goteborg =
                new Municipality("1480", "Göteborg", "kommun-1480@kommunfix.example");
        when(repository.findCovering(57.6953, 11.9922)).thenReturn(Optional.of(goteborg));

        assertThat(service.findAt(57.6953, 11.9922)).containsSame(goteborg);
    }

    @Test
    void findAtOutsideSwedensAreaIsEmptyWithoutAQuery() {
        assertThat(service.findAt(0, 105)).isEmpty();
        verifyNoInteractions(repository);
    }
}
