package se.kommunfix.road;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

/**
 * NVDB's road owners (migration V8) give the right owner and road number at known points: the same
 * points as scripts/road-owners/check-known-points.sql, here through the real {@link
 * RoadOwnerService} on every build. Each point is the middle of a segment of the data, so it is
 * within a metre of that road.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(RoadOwnerService.class)
class RoadOwnerKnownPointsTest {

    @Autowired private RoadOwnerService service;

    @ParameterizedTest(name = "{0}: {3} {4}")
    @CsvSource(
            delimiter = '|',
            nullValues = "-",
            textBlock =
                    """
                    E6.20, Göteborg              | 57.65093 | 11.90838 | STATE     | E6.20
                    E20, Göteborg                | 57.71681 | 11.99719 | STATE     | E20
                    road 40, Härryda             | 57.67463 | 12.35046 | STATE     | 40
                    roads 27/40 shared, Härryda  | 57.67846 | 12.33071 | STATE     | 27/40
                    municipal street, Göteborg   | 57.68240 | 11.87668 | MUNICIPAL | -
                    municipal street, Härryda    | 57.64749 | 12.14553 | MUNICIPAL | -
                    private road, Göteborg       | 57.81094 | 11.98239 | PRIVATE   | -
                    private road, Härryda        | 57.65536 | 12.27952 | PRIVATE   | -
                    """)
    void aKnownRoad(
            String place, double latitude, double longitude, RoadOwner owner, String roadNumber) {
        assertThat(service.findNear(latitude, longitude))
                .as(place)
                .contains(new Road(owner, roadNumber));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    Delsjön, no road within 25 m | 57.69050 | 12.04000
                    Stockholm, outside the data  | 59.32510 | 18.07070
                    """)
    void noRoadWithin25Metres(String place, double latitude, double longitude) {
        assertThat(service.findNear(latitude, longitude)).as(place).isEmpty();
    }
}
