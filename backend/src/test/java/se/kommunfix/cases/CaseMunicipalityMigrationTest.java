package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Migration V6 gives every case that existed before it its municipality, found from its position in
 * the real borders of V5. A case outside every municipality keeps none, also one so far from Sweden
 * that PostGIS could not convert its position (the migration must not fail on it). Runs the real
 * migrations into a separate, throwaway schema of the PostGIS test database.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // Flyway uses its own connections
class CaseMunicipalityMigrationTest {

    private static final String SCHEMA = "v6_backfill_check";

    @Autowired private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    /** Public stays on the search path: PostGIS's types and functions live there. */
    private Flyway flywayUpTo(String version) {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA, "public")
                .createSchemas(true)
                .target(version)
                .load();
    }

    @AfterEach
    void dropSchema() {
        jdbc().execute("drop schema if exists " + SCHEMA + " cascade");
    }

    private UUID oldCase(double latitude, double longitude) {
        UUID id = UUID.randomUUID();
        jdbc().update(
                        "insert into "
                                + SCHEMA
                                + ".cases (id, title, description, category, latitude, longitude,"
                                + " image_key, status, created_at)"
                                + " values (?, 't', 'd', 'OTHER', ?, ?, ?, 'DRAFT', ?)",
                        id,
                        latitude,
                        longitude,
                        UUID.randomUUID(),
                        Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
        return id;
    }

    private String municipalityOf(UUID id) {
        return jdbc().queryForObject(
                        "select municipality_code from " + SCHEMA + ".cases where id = ?",
                        String.class,
                        id);
    }

    @Test
    void existingCasesGetTheMunicipalityAtTheirPosition() {
        flywayUpTo("5").migrate();
        UUID goteborg = oldCase(57.7066, 11.9668);
        UUID territorialSea = oldCase(57.1000, 12.1000);
        UUID openSea = oldCase(57.1000, 11.5800);
        UUID farAway = oldCase(-90, 180);

        flywayUpTo("6").migrate();

        assertThat(municipalityOf(goteborg)).isEqualTo("1480");
        assertThat(municipalityOf(territorialSea)).isEqualTo("1383");
        assertThat(municipalityOf(openSea)).isNull();
        assertThat(municipalityOf(farAway)).isNull();
    }

    @Test
    void aCaseCanOnlyPointToAMunicipalityThatExists() {
        flywayUpTo("6").migrate();
        UUID id = oldCase(57.7066, 11.9668);

        assertThatThrownBy(() ->
                        jdbc().update(
                                        "update "
                                                + SCHEMA
                                                + ".cases set municipality_code = '9999'"
                                                + " where id = ?",
                                        id))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cases_municipality_fkey");
    }
}
