package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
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
 * Migration V4 (background delivery) on cases that existed before it: every case gets its attempts
 * counted from the history, and every case still waiting for delivery (including one that used up
 * the old manual retries) becomes due now, so the background job picks it up. Runs the real
 * migrations into a separate, throwaway schema of the PostGIS test database.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // Flyway uses its own connections
class BackgroundDeliveryMigrationTest {

    private static final String SCHEMA = "v4_backfill_check";

    @Autowired private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    /** Public stays on the search path: V3 needs PostGIS's geometry type, which lives there. */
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

    /** Inserts a case the way V1–V3 stored it, with one history row per status. */
    private UUID oldCase(String status, String... history) {
        UUID id = UUID.randomUUID();
        Timestamp createdAt = Timestamp.from(Instant.parse("2026-12-01T10:00:00Z"));
        jdbc().update(
                        "insert into "
                                + SCHEMA
                                + ".cases (id, title, description, category, latitude,"
                                + " longitude, image_key, status, created_at)"
                                + " values (?, 't', 'd', 'OTHER', 1, 1, ?, ?, ?)",
                        id,
                        UUID.randomUUID(),
                        status,
                        createdAt);
        for (String event : history) {
            jdbc().update(
                            "insert into "
                                    + SCHEMA
                                    + ".case_events (case_id, status, occurred_at)"
                                    + " values (?, ?, ?)",
                            id,
                            event,
                            createdAt);
        }
        return id;
    }

    private Map<String, Object> deliveryColumnsOf(UUID id) {
        return jdbc().queryForMap(
                        "select attempts_started, next_attempt_at from "
                                + SCHEMA
                                + ".cases where id = ?",
                        id);
    }

    @Test
    void existingCasesGetTheirAttemptsAndWaitingOnesBecomeDue() {
        flywayUpTo("3").migrate();
        UUID draft = oldCase("DRAFT", "DRAFT");
        UUID sent = oldCase("SENT", "DRAFT", "SUBMITTED", "DELIVERY_FAILED", "SENT");
        UUID stuck =
                oldCase(
                        "DELIVERY_FAILED",
                        "DRAFT",
                        "SUBMITTED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED");
        UUID submitted = oldCase("SUBMITTED", "DRAFT", "SUBMITTED");

        flywayUpTo("4").migrate();

        assertThat(deliveryColumnsOf(draft))
                .containsEntry("attempts_started", 0)
                .containsEntry("next_attempt_at", null);
        assertThat(deliveryColumnsOf(sent))
                .containsEntry("attempts_started", 2)
                .containsEntry("next_attempt_at", null);
        assertThat(deliveryColumnsOf(stuck)).containsEntry("attempts_started", 3);
        assertThat(deliveryColumnsOf(stuck).get("next_attempt_at")).isNotNull();
        assertThat(deliveryColumnsOf(submitted)).containsEntry("attempts_started", 0);
        assertThat(deliveryColumnsOf(submitted).get("next_attempt_at")).isNotNull();
    }

    @Test
    void afterV4BothTablesAcceptNeedsAttention() {
        flywayUpTo("4").migrate();
        UUID id = oldCase("NEEDS_ATTENTION", "DRAFT", "SUBMITTED", "NEEDS_ATTENTION");

        assertThat(deliveryColumnsOf(id)).containsEntry("attempts_started", 0);
    }

    @Test
    void onlyACaseWaitingForDeliveryMayHaveADueTime() {
        flywayUpTo("4").migrate();
        UUID sent = oldCase("SENT");

        assertThatThrownBy(() ->
                        jdbc().update(
                                        "update "
                                                + SCHEMA
                                                + ".cases set next_attempt_at = now()"
                                                + " where id = ?",
                                        sent))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cases_next_attempt_only_while_delivering");
    }

    @Test
    void theAttemptCountCannotBeNegative() {
        flywayUpTo("4").migrate();
        UUID draft = oldCase("DRAFT");

        assertThatThrownBy(() ->
                        jdbc().update(
                                        "update "
                                                + SCHEMA
                                                + ".cases set attempts_started = -1"
                                                + " where id = ?",
                                        draft))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cases_attempts_started_range");
    }
}
