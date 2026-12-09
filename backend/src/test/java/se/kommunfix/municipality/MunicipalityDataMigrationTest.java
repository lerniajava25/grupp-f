package se.kommunfix.municipality;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The municipality rows from migration V5 (generated from Lantmäteriet's "Kommun, län och rike" by
 * scripts/municipalities/generate-migration.sh). Test-only rows (codes 99xx) are left out: other
 * tests add them to the shared test database.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class MunicipalityDataMigrationTest {

    private static final String REAL = "code not like '99%'";

    @Autowired private JdbcTemplate jdbc;

    private Integer count(String where) {
        return jdbc.queryForObject(
                "select count(*) from municipalities where " + REAL + " and " + where,
                Integer.class);
    }

    @Test
    void allOf290MunicipalitiesAreThere() {
        assertThat(count("true")).isEqualTo(290);
    }

    @Test
    void everyBoundaryIsAValidMultiPolygonInSweref99Tm() {
        assertThat(
                        count(
                                "ST_IsValid(boundary) and ST_SRID(boundary) = 3006"
                                        + " and GeometryType(boundary) = 'MULTIPOLYGON'"))
                .isEqualTo(290);
    }

    @Test
    void everyContactAddressIsTheMunicipalitysPlaceholder() {
        assertThat(count("contact_email = 'kommun-' || code || '@kommunfix.example'"))
                .isEqualTo(290);
    }

    @Test
    void knownMunicipalitiesHaveTheirShortNames() {
        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        "select code, name from municipalities"
                                + " where code in ('0180', '1480', '2584', '0980') order by code");

        assertThat(rows)
                .extracting(row -> row.get("code") + " " + row.get("name"))
                .containsExactly("0180 Stockholm", "0980 Gotland", "1480 Göteborg", "2584 Kiruna");
    }

    @Test
    void noTwoMunicipalitiesOverlap() {
        Integer overlapping =
                jdbc.queryForObject(
                        "select count(*) from municipalities a join municipalities b"
                                + " on a.code < b.code and a.boundary && b.boundary"
                                + " and ST_Overlaps(a.boundary, b.boundary)"
                                + " where a."
                                + REAL
                                + " and b."
                                + REAL,
                        Integer.class);

        assertThat(overlapping).isZero();
    }
}
