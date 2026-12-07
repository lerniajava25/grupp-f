package se.kommunfix.municipality;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/**
 * The point lookup in {@link MunicipalityRepository} against the real PostGIS test database, with
 * test-only rows ({@link TestMunicipalities}). Every test is rolled back afterwards.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class MunicipalityRepositoryTest {

    @Autowired private MunicipalityRepository repository;
    @Autowired private TestEntityManager entityManager;

    private void insert(String sql) {
        entityManager.getEntityManager().createNativeQuery(sql).executeUpdate();
    }

    @Test
    void findsTheMunicipalityThatCoversThePoint() {
        insert(TestMunicipalities.insertBox("9911", "Testby", -1000, 1000));

        Municipality found =
                repository
                        .findCovering(TestMunicipalities.LATITUDE, TestMunicipalities.LONGITUDE)
                        .orElseThrow();

        assertThat(found.getCode()).isEqualTo("9911");
        assertThat(found.getName()).isEqualTo("Testby");
        assertThat(found.getContactEmail()).isEqualTo("kommun-9911@kommunfix.example");
    }

    @Test
    void aPointOutsideEveryMunicipalityFindsNothing() {
        insert(TestMunicipalities.insertBox("9912", "Testby", -1000, 1000));

        assertThat(
                        repository.findCovering(
                                TestMunicipalities.SEA_LATITUDE, TestMunicipalities.LONGITUDE))
                .isEmpty();
    }

    @Test
    void aPointOnASharedBorderBelongsToTheLowestCode() {
        insert(TestMunicipalities.insertBox("9914", "Östra testby", 0, 2000));
        insert(TestMunicipalities.insertBox("9913", "Västra testby", -2000, 0));

        assertThat(
                        repository
                                .findCovering(
                                        TestMunicipalities.LATITUDE, TestMunicipalities.LONGITUDE)
                                .orElseThrow()
                                .getCode())
                .isEqualTo("9913");
    }
}
