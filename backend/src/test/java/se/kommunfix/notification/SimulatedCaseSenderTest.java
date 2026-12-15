package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * The simulated recipient: delivers by logging the case id only (not even the municipality's
 * address), or fails when configured.
 */
@ExtendWith(OutputCaptureExtension.class)
class SimulatedCaseSenderTest {

    private static final UUID CASE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static CaseMessage message() {
        return new CaseMessage(
                CASE_ID,
                "kommun-1480@kommunfix.example",
                "Göteborg",
                "Anna Anderssons gatlykta",
                "Gatubelysning",
                "Lyktan utanför Storgatan 1 lyser inte.",
                63.825847,
                20.263035,
                UUID.fromString("00000000-0000-4000-8000-000000000001"),
                Instant.parse("2026-12-06T10:15:30Z"));
    }

    private static SimulatedCaseSender sender(boolean failDeliveries) {
        return new SimulatedCaseSender(new SimulatedSenderProperties(failDeliveries));
    }

    @Test
    void deliversAndLogsOnlyTheCaseId(CapturedOutput output) {
        assertThatCode(() -> sender(false).send(message())).doesNotThrowAnyException();

        assertThat(output)
                .contains(CASE_ID.toString())
                .doesNotContain("kommun-1480")
                .doesNotContain("Göteborg")
                .doesNotContain("Anna")
                .doesNotContain("Storgatan")
                .doesNotContain("63.825847")
                .doesNotContain("20.263035");
    }

    @Test
    void failsEveryDeliveryWhenConfiguredTo(CapturedOutput output) {
        assertThatThrownBy(() -> sender(true).send(message()))
                .isInstanceOf(DeliveryFailedException.class);

        assertThat(output).doesNotContain("Anna").doesNotContain("Storgatan");
    }

    @Test
    void theMessageNeverPrintsItsContent() {
        assertThat(message().toString())
                .contains(CASE_ID.toString())
                .doesNotContain("Anna")
                .doesNotContain("Storgatan")
                .doesNotContain("63.825847")
                .doesNotContain("kommun-1480")
                .doesNotContain("Göteborg");
    }
}
