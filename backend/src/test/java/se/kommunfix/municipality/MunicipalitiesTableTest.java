package se.kommunfix.municipality;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/**
 * The municipality registry table (migration V3) against the real PostGIS test database. The
 * database is shared by all tests: rows here use codes that no real municipality has (99xx) and
 * every test is rolled back afterwards.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class MunicipalitiesTableTest {

    /** A 1 km square around Liseberg in Göteborg, in SWEREF 99 TM (EPSG:3006). */
    private static final String SQUARE_AROUND_LISEBERG =
            "ST_Multi(ST_Expand(ST_Transform(ST_SetSRID(ST_MakePoint(11.9922, 57.6953), 4326),"
                    + " 3006), 500))";

    @Autowired private TestEntityManager entityManager;

    private int insert(String code, String contactEmail, String boundarySql) {
        return entityManager
                .getEntityManager()
                .createNativeQuery(
                        "insert into municipalities (code, name, contact_email, boundary)"
                                + " values (:code, 'Testkommun', :email, "
                                + boundarySql
                                + ")")
                .setParameter("code", code)
                .setParameter("email", contactEmail)
                .executeUpdate();
    }

    private Object single(String sql) {
        return entityManager.getEntityManager().createNativeQuery(sql).getSingleResult();
    }

    @Test
    void aMunicipalityWithAPlaceholderAddressCanBeStored() {
        assertThat(insert("9901", "kommun-9901@kommunfix.example", SQUARE_AROUND_LISEBERG))
                .isEqualTo(1);
    }

    @Test
    void aWgs84PointIsFoundInsideItsMunicipality() {
        insert("9902", "kommun-9902@kommunfix.example", SQUARE_AROUND_LISEBERG);

        Object covered =
                single(
                        "select ST_Covers(boundary, ST_Transform(ST_SetSRID("
                                + "ST_MakePoint(11.9922, 57.6953), 4326), 3006))"
                                + " from municipalities where code = '9902'");

        assertThat(covered).isEqualTo(true);
    }

    @Test
    void theBoundaryHasASpatialIndex() {
        Object indexDefinition =
                single(
                        "select indexdef from pg_indexes"
                                + " where indexname = 'municipalities_boundary_gix'");

        assertThat((String) indexDefinition).containsIgnoringCase("using gist (boundary)");
    }

    @Test
    void theCodeMustBeFourDigits() {
        assertThatThrownBy(() ->
                        insert("99A1", "kommun-99a1@kommunfix.example", SQUARE_AROUND_LISEBERG))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("municipalities_code_format");
    }

    @Test
    void aRealLookingContactAddressIsRefused() {
        assertThatThrownBy(() -> insert("9903", "registrator@kommun.se", SQUARE_AROUND_LISEBERG))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("municipalities_contact_email_placeholder");
    }

    @Test
    void aSelfIntersectingBoundaryIsRefused() {
        assertThatThrownBy(() ->
                        insert(
                                "9904",
                                "kommun-9904@kommunfix.example",
                                "ST_GeomFromText('MULTIPOLYGON(((0 0, 10 10, 10 0, 0 10,"
                                        + " 0 0)))', 3006)"))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("municipalities_boundary_valid");
    }

    @Test
    void aBoundaryInAnotherCoordinateSystemIsRefused() {
        assertThatThrownBy(() ->
                        insert(
                                "9905",
                                "kommun-9905@kommunfix.example",
                                "ST_GeomFromText('MULTIPOLYGON(((11 57, 12 57, 12 58,"
                                        + " 11 57)))', 4326)"))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("SRID");
    }
}
