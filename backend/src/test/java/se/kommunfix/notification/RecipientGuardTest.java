package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Nothing may ever reach a real municipality: only addresses in the reserved test domain
 * kommunfix.example pass (the same rule as the database CHECK in migration V3).
 */
class RecipientGuardTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "kommun-1480@kommunfix.example",
                "noreply@kommunfix.example",
                "kommun-0114@KOMMUNFIX.Example"
            })
    void addressesInTheTestDomainPass(String address) {
        assertThat(RecipientGuard.requireTestAddress(address)).isEqualTo(address);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
            strings = {
                "arenden@goteborg.se",
                "someone@gmail.com",
                "kommun-1480@kommun.example",
                "kommun-1480@kommunfix.example.evil.com",
                "kommun-1480@evil-kommunfix.example",
                "kommun-1480@sub.kommunfix.example",
                "@kommunfix.example",
                "kommunfix.example",
                "a@b.se@kommunfix.example",
                "\"a@b.se\"@kommunfix.example",
                "kommun-1480@kommunfix.example ",
                " kommun-1480@kommunfix.example",
                "kommun-1480@kommunfix.example\r\nBcc: someone@gmail.com",
                "kommun 1480@kommunfix.example",
                "kommun-1480@kommunfix.example,someone@gmail.com"
            })
    void everythingElseIsRefusedAsAPermanentError(String address) {
        assertThatThrownBy(() -> RecipientGuard.requireTestAddress(address))
                .isInstanceOf(PermanentDeliveryFailureException.class)
                .hasMessageNotContaining("gmail")
                .hasMessageNotContaining("goteborg");
    }
}
