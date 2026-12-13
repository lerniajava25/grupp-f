package se.kommunfix;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Logged-in browsers for tests over real HTTP. Every call makes a new account. */
public final class TestAccounts {

    public static final String PASSWORD = "korrekt häst batteri";

    /** A newly registered, logged-in CITIZEN. */
    public static TestBrowser citizen(RestTestClient http) {
        TestBrowser browser = new TestBrowser(http).fetchCsrfToken();
        assertThat(
                        browser.post(
                                        "/api/auth/register",
                                        """
                                        {"email": "citizen-%s@example.se", "password": "%s"}
                                        """
                                                .formatted(UUID.randomUUID(), PASSWORD))
                                .getStatus())
                .isEqualTo(HttpStatus.CREATED);
        return browser;
    }

    /**
     * A logged-in STAFF member. Staff are never created through the API, so the row is put in the
     * database with the application's own encoder, then the browser logs in as usual.
     */
    public static TestBrowser staff(
            RestTestClient http, JdbcTemplate jdbc, PasswordEncoder encoder) {
        String email = "staff-" + UUID.randomUUID() + "@kommun.example";
        jdbc.update(
                "insert into users (id, email, password_hash, role, created_at)"
                        + " values (?, ?, ?, 'STAFF', ?)",
                UUID.randomUUID(),
                email,
                encoder.encode(PASSWORD),
                Timestamp.from(Instant.now()));
        TestBrowser browser = new TestBrowser(http).fetchCsrfToken();
        assertThat(
                        browser.post(
                                        "/api/auth/login",
                                        """
                                        {"email": "%s", "password": "%s"}
                                        """
                                                .formatted(email, PASSWORD))
                                .getStatus())
                .isEqualTo(HttpStatus.OK);
        return browser;
    }

    private TestAccounts() {}
}
