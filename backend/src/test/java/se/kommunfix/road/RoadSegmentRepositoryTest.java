package se.kommunfix.road;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/**
 * The nearest-segment lookup of {@link RoadSegmentRepository} against the real PostGIS test
 * database, with test-only segments ({@link TestRoads}). Every test is rolled back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RoadSegmentRepositoryTest {

    @Autowired private RoadSegmentRepository repository;
    @Autowired private TestEntityManager entityManager;

    private void insert(String sql) {
        entityManager.getEntityManager().createNativeQuery(sql).executeUpdate();
    }

    private RoadSegment nearestWithin25Metres() {
        return repository.findNearest(TestRoads.LATITUDE, TestRoads.LONGITUDE, 25).orElseThrow();
    }

    @Test
    void findsTheSegmentNextToThePosition() {
        insert(TestRoads.insert(1, "STATE", "40", 10));

        RoadSegment found = nearestWithin25Metres();

        assertThat(found.getOwner()).isEqualTo("STATE");
        assertThat(found.getRoadNumber()).isEqualTo("40");
    }

    @Test
    void theNearestOfSeveralSegmentsWins() {
        insert(TestRoads.insert(2, "STATE", "40", 20));
        insert(TestRoads.insert(3, "MUNICIPAL", null, -8));

        assertThat(nearestWithin25Metres().getOwner()).isEqualTo("MUNICIPAL");
    }

    @Test
    void aSegmentFartherThanTheLimitIsNotFound() {
        insert(TestRoads.insert(4, "STATE", "40", 30));

        assertThat(repository.findNearest(TestRoads.LATITUDE, TestRoads.LONGITUDE, 25)).isEmpty();
    }

    @Test
    void theLimitIsInMetres() {
        insert(TestRoads.insert(5, "PRIVATE", null, 24));

        assertThat(repository.findNearest(TestRoads.LATITUDE, TestRoads.LONGITUDE, 23)).isEmpty();
        assertThat(repository.findNearest(TestRoads.LATITUDE, TestRoads.LONGITUDE, 25)).isPresent();
    }

    @Test
    void aSegmentWithoutOwnerIsStillFound() {
        insert(TestRoads.insert(6, null, "40", 5));

        RoadSegment found = nearestWithin25Metres();

        assertThat(found.getOwner()).isNull();
        assertThat(found.getRoadNumber()).isEqualTo("40");
    }
}
