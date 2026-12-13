package se.kommunfix.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Migration V7: the table {@code users} and the rules the database itself enforces. Runs the real
 * migrations into a separate, throwaway schema of the PostGIS test database.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // Flyway uses its own connections
class UsersMigrationTest {

    private static final String SCHEMA = "v7_users_check";

    @Autowired private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void migrate() {
        Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA, "public")
                .createSchemas(true)
                .target("7")
                .load()
                .migrate();
    }

    @AfterEach
    void dropSchema() {
        jdbc().execute("drop schema if exists " + SCHEMA + " cascade");
    }

    private void insert(String email, String role) {
        jdbc().update(
                        "insert into "
                                + SCHEMA
                                + ".users (id, email, password_hash, role, created_at)"
                                + " values (?, ?, '{bcrypt}x', ?, ?)",
                        UUID.randomUUID(),
                        email,
                        role,
                        Timestamp.from(Instant.parse("2026-12-13T10:00:00Z")));
    }

    @Test
    void aNewAccountHasNoFailedLoginsAndNoLock() {
        insert("anna@example.se", "CITIZEN");

        assertThat(
                        jdbc().queryForMap(
                                        "select failed_logins, locked_until from "
                                                + SCHEMA
                                                + ".users where email = 'anna@example.se'"))
                .containsEntry("failed_logins", 0)
                .containsEntry("locked_until", null);
    }

    @Test
    void anEmailCanOnlyBeUsedOnce() {
        insert("anna@example.se", "CITIZEN");

        assertThatThrownBy(() -> insert("anna@example.se", "STAFF"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_email_key");
    }

    @Test
    void anEmailIsStoredLowerCase() {
        assertThatThrownBy(() -> insert("Anna@Example.se", "CITIZEN"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_email_lower");
    }

    @Test
    void theRoleIsCitizenOrStaff() {
        insert("staff@example.se", "STAFF");

        assertThatThrownBy(() -> insert("admin@example.se", "ADMIN"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_role_valid");
    }

    @Test
    void failedLoginsCannotBeNegative() {
        insert("anna@example.se", "CITIZEN");

        assertThatThrownBy(() ->
                        jdbc().update(
                                        "update "
                                                + SCHEMA
                                                + ".users set failed_logins = -1"
                                                + " where email = 'anna@example.se'"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_failed_logins_range");
    }
}
