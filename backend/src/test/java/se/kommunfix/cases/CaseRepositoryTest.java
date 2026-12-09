package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;

/**
 * {@link CaseRepository} against the real PostGIS test database, with the schema from the Flyway
 * migrations (Hibernate only validates it). The database is shared by all tests: never assume the
 * table is empty. Each test runs in a transaction that is rolled back afterwards.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CaseRepositoryTest {

    private static final UUID IMAGE_KEY = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Autowired private CaseRepository repository;
    @Autowired private TestEntityManager entityManager;

    private static Case streetLight() {
        return new Case(
                "Trasig gatlykta",
                "Lyktan vid gångvägen lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                IMAGE_KEY);
    }

    /** Saves, then forgets everything Hibernate cached, so the next read really hits the table. */
    private Case saveAndClear(Case newCase) {
        Case saved = repository.saveAndFlush(newCase);
        entityManager.clear();
        return saved;
    }

    @Test
    void savingGivesTheCaseAnId() {
        Case saved = repository.saveAndFlush(streetLight());

        assertThat(saved.getId()).isNotNull();
    }

    @Test
    void aSavedCaseCanBeReadBackWithAllItsFields() {
        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Case saved = saveAndClear(streetLight());

        Case found = repository.findById(saved.getId()).orElseThrow();

        assertThat(found).isNotSameAs(saved);
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getTitle()).isEqualTo("Trasig gatlykta");
        assertThat(found.getDescription()).isEqualTo("Lyktan vid gångvägen lyser inte.");
        assertThat(found.getCategory()).isEqualTo(Category.STREET_LIGHTING);
        assertThat(found.getLatitude()).isEqualTo(57.7066);
        assertThat(found.getLongitude()).isEqualTo(11.9668);
        assertThat(found.getImageKey()).isEqualTo(IMAGE_KEY);
        assertThat(found.getStatus()).isEqualTo(CaseStatus.DRAFT);
        assertThat(found.getCreatedAt()).isEqualTo(saved.getCreatedAt());
        assertThat(found.getCreatedAt()).isBetween(before, Instant.now());
    }

    @Test
    void enumsAreStoredByTheirNamesNotTheirDisplayNames() {
        Case saved = saveAndClear(streetLight());

        Object[] row =
                (Object[])
                        entityManager
                                .getEntityManager()
                                .createNativeQuery(
                                        "select category, status from cases where id = :id")
                                .setParameter("id", saved.getId())
                                .getSingleResult();

        assertThat(row).containsExactly("STREET_LIGHTING", "DRAFT");
    }

    @Test
    void unknownIdIsNotFound() {
        assertThat(repository.findById(UUID.randomUUID())).isEmpty();
    }

    /** Later blocks add derived queries, which are JPQL naming the entity ("Case" is a keyword). */
    @Test
    void jpqlCanNameTheEntity() {
        Case saved = saveAndClear(streetLight());

        List<Case> drafts =
                entityManager
                        .getEntityManager()
                        .createQuery(
                                "select c from Case c where c.status = :status and c.id = :id",
                                Case.class)
                        .setParameter("status", CaseStatus.DRAFT)
                        .setParameter("id", saved.getId())
                        .getResultList();

        assertThat(drafts).extracting(Case::getId).containsExactly(saved.getId());
    }

    // ------------------------------------------------ the migration's constraints

    /** Inserts a row with SQL, past the entity, so only the database's own checks apply. */
    private int insertRow(double latitude, double longitude, String status) {
        return entityManager
                .getEntityManager()
                .createNativeQuery(
                        "insert into cases (id, title, description, category, latitude,"
                                + " longitude, image_key, status, created_at) values (:id, 't',"
                                + " 'd', 'OTHER', :lat, :lon, :key, :status, now())")
                .setParameter("id", UUID.randomUUID())
                .setParameter("lat", latitude)
                .setParameter("lon", longitude)
                .setParameter("key", IMAGE_KEY)
                .setParameter("status", status)
                .executeUpdate();
    }

    @Test
    void theDatabaseAcceptsAValidRow() {
        assertThat(insertRow(-90, 180, "SUBMITTED")).isEqualTo(1);
    }

    @Test
    void theDatabaseRejectsALatitudeOutOfRange() {
        assertThatThrownBy(() -> insertRow(90.5, 0, "DRAFT"))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("cases_latitude_range");
    }

    @Test
    void theDatabaseRejectsALongitudeOutOfRange() {
        assertThatThrownBy(() -> insertRow(0, -180.5, "DRAFT"))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("cases_longitude_range");
    }

    @Test
    void theDatabaseRejectsAnUnknownStatus() {
        assertThatThrownBy(() -> insertRow(0, 0, "ARCHIVED"))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("cases_status_valid");
    }

    @Test
    void aCaseKeepsItsMunicipality() {
        Municipality goteborg = entityManager.find(Municipality.class, "1480");
        Case saved =
                saveAndClear(
                        new Case(
                                "Trasig gatlykta",
                                "Lyktan vid gångvägen lyser inte.",
                                Category.STREET_LIGHTING,
                                57.7066,
                                11.9668,
                                IMAGE_KEY,
                                goteborg));

        Case read = repository.findById(saved.getId()).orElseThrow();

        assertThat(read.getMunicipality().getCode()).isEqualTo("1480");
    }

    @Test
    void aCaseWithoutAMunicipalityHasNone() {
        Case saved = saveAndClear(streetLight());

        assertThat(repository.findById(saved.getId()).orElseThrow().getMunicipality()).isNull();
    }
}
