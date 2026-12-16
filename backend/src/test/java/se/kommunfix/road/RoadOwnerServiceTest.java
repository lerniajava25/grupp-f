package se.kommunfix.road;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/** {@link RoadOwnerService} without a database: the repository is a mock. */
class RoadOwnerServiceTest {

    private static final double LATITUDE = 57.7;
    private static final double LONGITUDE = 12.0;

    private final RoadSegmentRepository repository = mock(RoadSegmentRepository.class);
    private final RoadOwnerService service = new RoadOwnerService(repository);

    private void nearest(String owner, String roadNumber) {
        when(repository.findNearest(LATITUDE, LONGITUDE, 25))
                .thenReturn(Optional.of(new RoadSegment(1, owner, roadNumber)));
    }

    @Test
    void aStateRoad() {
        nearest("STATE", "40");

        assertThat(service.findNear(LATITUDE, LONGITUDE)).contains(new Road(RoadOwner.STATE, "40"));
    }

    @Test
    void aMunicipalStreetWithoutNumber() {
        nearest("MUNICIPAL", null);

        assertThat(service.findNear(LATITUDE, LONGITUDE))
                .contains(new Road(RoadOwner.MUNICIPAL, null));
    }

    @Test
    void aPrivateRoad() {
        nearest("PRIVATE", null);

        assertThat(service.findNear(LATITUDE, LONGITUDE))
                .contains(new Road(RoadOwner.PRIVATE, null));
    }

    @Test
    void anUnknownOwnerIsARoadWithoutOwner() {
        nearest("SOMETHING_NEW", "40");

        assertThat(service.findNear(LATITUDE, LONGITUDE)).contains(new Road(null, "40"));
    }

    @Test
    void noRoadWithin25Metres() {
        when(repository.findNearest(LATITUDE, LONGITUDE, 25)).thenReturn(Optional.empty());

        assertThat(service.findNear(LATITUDE, LONGITUDE)).isEmpty();
    }

    @Test
    void theLimitIs25Metres() {
        assertThat(RoadOwnerService.MAX_DISTANCE_METRES).isEqualTo(25);
    }
}
