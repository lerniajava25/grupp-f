package se.kommunfix.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * The first staff account comes from KOMMUNFIX_STAFF_EMAIL and KOMMUNFIX_STAFF_PASSWORD at startup,
 * never through the API. Neither value is ever logged or shown in an error.
 */
@ExtendWith(OutputCaptureExtension.class)
class StaffAccountInitializerTest {

    private static final String EMAIL = "handlaggare@kommun.example";
    private static final String PASSWORD = "personalens hemliga fras";

    private final AccountService accounts = mock(AccountService.class);

    private void start(String email, String password) {
        new StaffAccountInitializer(accounts, new StaffProperties(email, password)).run(null);
    }

    private static Account existing(Role role) {
        return new Account(EMAIL, "{bcrypt}x", role, Instant.parse("2026-12-13T10:00:00Z"));
    }

    @Test
    void withoutSettingsThereIsNoStaffAccount(CapturedOutput output) {
        start("", "");

        verify(accounts, never()).create(any(), any(), any());
        assertThat(output).contains("No staff account configured");
    }

    @Test
    void onlyOneOfTheTwoSettingsStopsTheStartWithoutShowingIt(CapturedOutput output) {
        assertThatThrownBy(() -> start(EMAIL, ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("KOMMUNFIX_STAFF_PASSWORD")
                .hasMessageNotContaining(EMAIL);
        assertThatThrownBy(() -> start("", PASSWORD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("KOMMUNFIX_STAFF_EMAIL")
                .hasMessageNotContaining(PASSWORD);
        verify(accounts, never()).create(any(), any(), any());
        assertThat(output).doesNotContain(EMAIL).doesNotContain(PASSWORD);
    }

    @Test
    void aFreeEmailGetsAStaffAccountAndTheLogShowsNeitherValue(CapturedOutput output) {
        when(accounts.find(EMAIL)).thenReturn(Optional.empty());
        when(accounts.create(EMAIL, PASSWORD, Role.STAFF))
                .thenReturn(new AccountPrincipal(UUID.randomUUID(), EMAIL, Role.STAFF));

        start(EMAIL, PASSWORD);

        verify(accounts).create(EMAIL, PASSWORD, Role.STAFF);
        assertThat(output).contains("Staff account created").doesNotContain(EMAIL);
        assertThat(output).doesNotContain(PASSWORD);
    }

    @Test
    void anExistingStaffAccountIsLeftAloneItsPasswordIsNeverOverwritten() {
        when(accounts.find(EMAIL)).thenReturn(Optional.of(existing(Role.STAFF)));

        start(EMAIL, "ett helt annat lösenord");

        verify(accounts, never()).create(any(), any(), any());
    }

    @Test
    void aCitizenIsNeverPromotedTheStartStops() {
        when(accounts.find(EMAIL)).thenReturn(Optional.of(existing(Role.CITIZEN)));

        assertThatThrownBy(() -> start(EMAIL, PASSWORD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("citizen")
                .hasMessageNotContaining(EMAIL);
        verify(accounts, never()).create(any(), any(), any());
    }

    @Test
    void aPasswordOutsideThePolicyStopsTheStart() {
        when(accounts.find(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> start(EMAIL, "kort"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("KOMMUNFIX_STAFF_PASSWORD")
                .hasMessageNotContaining("kort");
        verify(accounts, never()).create(any(), any(), any());
    }

    @Test
    void theSettingsNeverPrintTheirValues() {
        assertThat(new StaffProperties(EMAIL, PASSWORD).toString())
                .doesNotContain(EMAIL)
                .doesNotContain(PASSWORD);
    }
}
