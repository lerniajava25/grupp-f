package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Migration V2 gives every case created before it a DRAFT event at its creation time. Runs the real
 * migrations into a separate, throwaway schema of the PostGIS test database: first up to V1, then a
 * case is inserted the old way, then V2.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // Flyway uses its own connections
class CaseEventsMigrationTest {

    private static final String SCHEMA = "v2_backfill_check";

    @Autowired private DataSource dataSource;

    private Flyway flywayUpTo(String version) {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .createSchemas(true)
                .target(version)
                .load();
    }

    @AfterEach
    void dropSchema() {
        new JdbcTemplate(dataSource).execute("drop schema if exists " + SCHEMA + " cascade");
    }

    @Test
    void anExistingCaseGetsItsDraftEvent() {
        flywayUpTo("1").migrate();
        UUID id = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-11-20T14:30:15.123456Z");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update(
                "insert into "
                        + SCHEMA
                        + ".cases (id, title, description, category, latitude, longitude,"
                        + " image_key, status, created_at) values (?, 't', 'd', 'OTHER', 1, 1, ?,"
                        + " 'DRAFT', ?)",
                id,
                UUID.randomUUID(),
                Timestamp.from(createdAt));

        flywayUpTo("2").migrate();

        Map<String, Object> event =
                jdbc.queryForMap(
                        "select status, occurred_at from "
                                + SCHEMA
                                + ".case_events"
                                + " where case_id = ?",
                        id);
        assertThat(event.get("status")).isEqualTo("DRAFT");
        assertThat(
                        ((Timestamp) event.get("occurred_at"))
                                .toInstant()
                                .truncatedTo(ChronoUnit.MICROS))
                .isEqualTo(createdAt);
    }
}
