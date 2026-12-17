package se.kommunfix.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The lockout against the real PostGIS test database and the real wiring (bcrypt, properties): a
 * failed login is saved although the login throws, the fifth locks the account, and a correct login
 * clears the count. The shared test database may hold other accounts: every test uses its own
 * email. Same test configuration as HealthEndpointTest, so the cached context (and its connection
 * pool) is shared.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccountLockoutIntegrationTest {

    private static final String PASSWORD = "korrekt häst batteri";

    @Autowired private AccountService accounts;
    @Autowired private JdbcTemplate jdbc;

    private String newAccount() {
        String email = "lockout-" + UUID.randomUUID() + "@example.se";
        accounts.register(email, PASSWORD);
        return email;
    }

    private Map<String, Object> row(String email) {
        return jdbc.queryForMap(
                "select failed_logins, locked_until, password_hash, role from users where email = ?",
                email);
    }

    private void failOnce(String email) {
        assertThatThrownBy(() -> accounts.authenticate(email, "fel lösenord!!"))
                .isInstanceOf(LoginFailedException.class);
    }

    @Test
    void theAccountIsStoredAsACitizenWithABcryptHash() {
        String email = newAccount();

        assertThat(row(email).get("role")).isEqualTo("CITIZEN");
        assertThat((String) row(email).get("password_hash")).startsWith("{bcrypt}$2");
    }

    @Test
    void aFailedLoginIsSavedEvenThoughTheLoginFails() {
        String email = newAccount();

        failOnce(email);

        assertThat(row(email).get("failed_logins")).isEqualTo(1);
    }

    @Test
    void theFifthFailureLocksTheAccountInTheDatabase() {
        String email = newAccount();
        for (int i = 0; i < 5; i++) {
            failOnce(email);
        }

        assertThat(row(email).get("locked_until")).isNotNull();
        assertThatThrownBy(() -> accounts.authenticate(email, PASSWORD))
                .isInstanceOf(LoginFailedException.class);
    }

    @Test
    void aCorrectLoginClearsTheCount() {
        String email = newAccount();
        failOnce(email);
        failOnce(email);

        accounts.authenticate(email.toUpperCase(java.util.Locale.ROOT), PASSWORD);

        assertThat(row(email).get("failed_logins")).isEqualTo(0);
    }
}
