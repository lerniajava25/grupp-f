package se.kommunfix.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** {@link AccountService} without Spring or a database (bcrypt at its lowest cost, for speed). */
class AccountServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");
    private static final String PASSWORD = "korrekt häst batteri";

    private final AccountRepository repository = mock(AccountRepository.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final AccountService service =
            new AccountService(
                    repository, encoder, new LoginProperties(5, Duration.ofMinutes(15)), clock);

    private Account stored(String email, Role role) {
        Account account = new Account(email, encoder.encode(PASSWORD), role, NOW);
        when(repository.findLockedByEmail(email)).thenReturn(Optional.of(account));
        return account;
    }

    // --- registration ---

    @Test
    void registerCreatesACitizenWithTheEmailNormalisedAndThePasswordHashed() {
        when(repository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));

        AccountPrincipal created = service.register("  Anna.Andersson@Example.SE ", PASSWORD);

        assertThat(created.email()).isEqualTo("anna.andersson@example.se");
        assertThat(created.role()).isEqualTo(Role.CITIZEN);
        verify(repository)
                .saveAndFlush(
                        org.mockito.ArgumentMatchers.argThat(account ->
                                account.getPasswordHash().startsWith("$2")
                                        && !account.getPasswordHash().contains(PASSWORD)
                                        && account.getRole() == Role.CITIZEN));
    }

    @Test
    void aTakenEmailIsRefused() {
        when(repository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("users_email_key"));

        assertThatThrownBy(() -> service.register("anna@example.se", PASSWORD))
                .isInstanceOf(EmailTakenException.class);
    }

    @Test
    void aPasswordOutsideThePolicyIsRefusedAndNothingIsSaved() {
        assertThatThrownBy(() -> service.register("anna@example.se", "för kort"))
                .isInstanceOfSatisfying(
                        InvalidAccountFieldsException.class,
                        e -> assertThat(e.fields()).containsExactly("password"));
        // 64 characters, but more than 72 bytes in UTF-8 (bcrypt reads only 72).
        assertThatThrownBy(() -> service.register("anna@example.se", "å".repeat(40)))
                .isInstanceOf(InvalidAccountFieldsException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    // --- login ---

    @Test
    void theRightPasswordLogsInAndClearsEarlierFailures() {
        Account account = stored("anna@example.se", Role.CITIZEN);
        account.recordFailedLogin(NOW, 5, Duration.ofMinutes(15));

        AccountPrincipal principal = service.authenticate("ANNA@example.se", PASSWORD);

        assertThat(principal.id()).isEqualTo(account.getId());
        assertThat(principal.role()).isEqualTo(Role.CITIZEN);
        assertThat(account.getFailedLogins()).isZero();
    }

    @Test
    void aWrongPasswordIsRefusedAndCounted() {
        Account account = stored("anna@example.se", Role.CITIZEN);

        assertThatThrownBy(() -> service.authenticate("anna@example.se", "fel lösenord!!"))
                .isInstanceOf(LoginFailedException.class);
        assertThat(account.getFailedLogins()).isEqualTo(1);
    }

    @Test
    void anUnknownEmailIsRefusedTheSameWay() {
        when(repository.findLockedByEmail("okand@example.se")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.authenticate("okand@example.se", PASSWORD))
                .isInstanceOf(LoginFailedException.class)
                .hasMessage(new LoginFailedException().getMessage());
    }

    @Test
    void theFifthFailureLocksTheAccountForFifteenMinutes() {
        Account account = stored("anna@example.se", Role.CITIZEN);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.authenticate("anna@example.se", "fel lösenord!!"))
                    .isInstanceOf(LoginFailedException.class);
        }

        assertThat(account.isLockedAt(NOW)).isTrue();
        assertThat(account.isLockedAt(NOW.plus(Duration.ofMinutes(15)))).isFalse();
    }

    @Test
    void aLockedAccountRefusesEvenTheRightPasswordWithTheSameAnswer() {
        Account account = stored("anna@example.se", Role.CITIZEN);
        for (int i = 0; i < 5; i++) {
            account.recordFailedLogin(NOW, 5, Duration.ofMinutes(15));
        }

        assertThatThrownBy(() -> service.authenticate("anna@example.se", PASSWORD))
                .isInstanceOf(LoginFailedException.class)
                .hasMessage(new LoginFailedException().getMessage());
        assertThat(account.isLockedAt(NOW)).isTrue();
    }

    @Test
    void afterTheLockEndsTheRightPasswordWorksAgain() {
        Account account = stored("anna@example.se", Role.CITIZEN);
        Instant earlier = NOW.minus(Duration.ofMinutes(16));
        for (int i = 0; i < 5; i++) {
            account.recordFailedLogin(earlier, 5, Duration.ofMinutes(15));
        }

        assertThat(service.authenticate("anna@example.se", PASSWORD).id())
                .isEqualTo(account.getId());
        assertThat(account.isLockedAt(NOW)).isFalse();
    }
}
