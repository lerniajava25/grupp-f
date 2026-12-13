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
 * Migration V10: who may open a case. A case has an owning account or the hash of its case key, at
 * most one of the two; cases from before V10 have neither. Runs the real migrations into a separate,
 * throwaway schema of the PostGIS test database.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED) // Flyway uses its own connections
class CaseOwnerAndKeyMigrationTest {

    private static final String SCHEMA = "v8_owner_key_check";
    private static final Timestamp CREATED = Timestamp.from(Instant.parse("2026-12-13T10:00:00Z"));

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

    private UUID anAccount() {
        UUID id = UUID.randomUUID();
        jdbc().update(
                        "insert into "
                                + SCHEMA
                                + ".users (id, email, password_hash, role, created_at)"
                                + " values (?, ?, '{bcrypt}x', 'CITIZEN', ?)",
                        id,
                        id + "@example.se",
                        CREATED);
        return id;
    }

    private int update(String set, UUID caseId, Object... values) {
        Object[] args = new Object[values.length + 1];
        System.arraycopy(values, 0, args, 0, values.length);
        args[values.length] = caseId;
        return jdbc().update("update " + SCHEMA + ".cases set " + set + " where id = ?", args);
    }

    @Test
    void aCaseFromBeforeV10HasNeitherOwnerNorKey() {
        flywayUpTo("9").migrate();
        UUID old = aCase();

        flywayUpTo("10").migrate();

        Map<String, Object> row =
                jdbc().queryForMap(
                                "select owner_id, key_hash from " + SCHEMA + ".cases where id = ?",
                                old);
        assertThat(row).containsEntry("owner_id", null).containsEntry("key_hash", null);
    }

    @Test
    void aCaseCanBeOwnedByAnAccountThatExists() {
        flywayUpTo("10").migrate();
        UUID id = aCase();

        assertThat(update("owner_id = ?", id, anAccount())).isEqualTo(1);
        assertThatThrownBy(() -> update("owner_id = ?", aCase(), UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cases_owner_fkey");
    }

    @Test
    void aKeyHashIsExactly32Bytes() {
        flywayUpTo("10").migrate();

        assertThat(update("key_hash = ?", aCase(), (Object) new byte[32])).isEqualTo(1);
        assertThatThrownBy(() -> update("key_hash = ?", aCase(), (Object) new byte[31]))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cases_key_hash_length");
    }

    @Test
    void aCaseHasAnOwnerOrAKeyNeverBoth() {
        flywayUpTo("10").migrate();
        UUID id = aCase();

        assertThatThrownBy(
                        () -> update("owner_id = ?, key_hash = ?", id, anAccount(), new byte[32]))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("cases_owner_or_key");
    }
}
