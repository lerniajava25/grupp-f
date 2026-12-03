package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LicensePlateRedactorTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ABC 123", "ABC123", "ABC-123", "ABC 12A", "ABC12A", "abc 123", "xyz12a", "MLB 84T"
            })
    void redactsSwedishPlates(String plate) {
        assertThat(LicensePlateRedactor.redact("Bilen " + plate + " står fel."))
                .isEqualTo("Bilen [registreringsnummer] står fel.");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "Hålet är 30 cm djupt och 2026 års asfalt.",
                "Skylten E4 vid kilometer 123.",
                "Lyktan nummer 12 på Storgatan.",
                "Vägen är ABCD 1234 enligt kartan.",
                "Klottret säger HEJ på väggen.",
            })
    void leavesOrdinaryTextAlone(String text) {
        assertThat(LicensePlateRedactor.redact(text)).isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"IAB 123", "QAB 123", "VAB 123"})
    void lettersNeverUsedOnSwedishPlatesAreNotPlates(String text) {
        assertThat(LicensePlateRedactor.redact(text)).isEqualTo(text);
    }

    @org.junit.jupiter.api.Test
    void nullIsEmpty() {
        assertThat(LicensePlateRedactor.redact(null)).isEmpty();
    }
}
