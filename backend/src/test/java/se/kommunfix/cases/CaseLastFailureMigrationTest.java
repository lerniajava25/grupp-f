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
 * Migration V11: the nullable column {@code last_failure}, a short reason code of the last failed
 * delivery. Only an upper-case code fits: never an address, a name or a mail server's reply. Runs
 * the real migrations into a separate, throwaway schema of the PostGIS test database.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // Flyway uses its own connections
class CaseLastFailureMigrationTest {

    private static final String SCHEMA = "v11_last_failure_check";
    private static final Timestamp CREATED = Timestamp.from(Instant.parse("2026-12-17T10:00:00Z"));

    @Autowired private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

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

    private UUID aCase() {
        UUID id = UUID.randomUUID();
        jdbc().update(
                        "insert into "
                                + SCHEMA
                                + ".cases (id, title, description, category, latitude, longitude,"
                                + " image_key, status, created_at)"
                                + " values (?, 't', 'd', 'OTHER', 57.7, 11.9, ?, 'DRAFT', ?)",
                        id,
                        UUID.randomUUID(),
                        CREATED);
        return id;
    }

    private int setFailure(UUID id, String value) {
        return jdbc().update(
                        "update " + SCHEMA + ".cases set last_failure = ? where id = ?", value, id);
    }

    @Test
    void aCaseFromBeforeV11HasNoFailure() {
        flywayUpTo("10").migrate();
        UUID old = aCase();

        flywayUpTo("11").migrate();

        assertThat(
                        jdbc().queryForObject(
                                        "select last_failure from "
                                                + SCHEMA
                                                + ".cases where id = ?",
                                        String.class,
                                        old))
                .isNull();
    }

    @Test
    void everyReasonCodeFits() {
        flywayUpTo("11").migrate();
        UUID id = aCase();

        for (FailureReason reason : FailureReason.values()) {
            assertThat(setFailure(id, reason.name())).isEqualTo(1);
        }
        assertThat(setFailure(id, null)).isEqualTo(1);
    }

    @Test
    void freeTextAnAddressOrAServerReplyDoesNotFit() {
        flywayUpTo("11").migrate();
        UUID id = aCase();

        for (String text :
                new String[] {
                    "anna.andersson@example.se",
                    "550 No such user",
                    "Mottagaren avvisade adressen",
                    "recipient_rejected",
                    ""
                }) {
            assertThatThrownBy(() -> setFailure(id, text))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("cases_last_failure_code");
        }
    }
}
