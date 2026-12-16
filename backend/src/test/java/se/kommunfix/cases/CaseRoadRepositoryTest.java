package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import se.kommunfix.ai.Category;
import se.kommunfix.road.Road;
import se.kommunfix.road.RoadOwner;

/** The road columns of migration V8 on cases, against the real test database. Rolled back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CaseRoadRepositoryTest {

    @Autowired private CaseRepository repository;
    @Autowired private TestEntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    private static Case draftOn(Road road) {
        return new Case(
                "Potthål",
                "Ett djupt hål i körbanan.",
                Category.STREETS,
                57.71681,
                11.99719,
                UUID.randomUUID(),
                null,
                CaseReporterTest.ANNA,
                road);
    }

    private Case saveAndRead(Case reported) {
        UUID id = repository.saveAndFlush(reported).getId();
        entityManager.clear();
        return repository.findById(id).orElseThrow();
    }

    @Test
    void theRoadIsStoredAndReadBack() {
        Case read = saveAndRead(draftOn(new Road(RoadOwner.STATE, "27/40")));

        assertThat(read.getRoadOwner()).isEqualTo(RoadOwner.STATE);
        assertThat(read.getRoadNumber()).isEqualTo("27/40");
    }

    @Test
    void aCaseWithoutARoadHasNone() {
        Case read = saveAndRead(draftOn(null));

        assertThat(read.getRoadOwner()).isNull();
        assertThat(read.getRoadNumber()).isNull();
    }

    @Test
    void theDatabaseRefusesAnUnknownRoadOwner() {
        UUID id = repository.saveAndFlush(draftOn(null)).getId();

        assertThatThrownBy(() ->
                        jdbc.update("update cases set road_owner = 'COUNTY' where id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
