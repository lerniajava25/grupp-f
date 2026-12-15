package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.notification.CaseReporter;

/** {@link CaseMessages}: the reporter goes along to the municipality. */
class CaseMessagesTest {

    private static Municipality goteborg() {
        Municipality goteborg = mock(Municipality.class);
        when(goteborg.getName()).thenReturn("Göteborg");
        when(goteborg.getContactEmail()).thenReturn("kommun-1480@kommunfix.example");
        return goteborg;
    }

    private static Case caseBy(Reporter reporter) {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                UUID.randomUUID(),
                goteborg(),
                reporter);
    }

    @Test
    void theReportersDetailsAreInTheMessage() {
        CaseMessage message = CaseMessages.of(caseBy(CaseReporterTest.ANNA));

        assertThat(message.reporter())
                .isEqualTo(
                        new CaseReporter(
                                "Anna",
                                "Andersson",
                                "anna.andersson@example.se",
                                "070-123 45 67",
                                "Storgatan 1, 411 01 Göteborg"));
    }

    @Test
    void aCaseWithoutAReporterHasNone() {
        assertThat(CaseMessages.of(caseBy(null)).reporter()).isNull();
    }
}
