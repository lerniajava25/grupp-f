package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.notification.CaseMessage;
import se.kommunfix.road.Road;
import se.kommunfix.road.RoadOwner;

/** {@link CaseMessages}: a case on a state road is addressed to Trafikverket, with the road. */
class CaseRoadMessagesTest {

    private static Case onRoad(Road road) {
        Municipality goteborg = mock(Municipality.class);
        when(goteborg.getName()).thenReturn("Göteborg");
        when(goteborg.getContactEmail()).thenReturn("kommun-1480@kommunfix.example");
        return new Case(
                "Potthål",
                "Ett djupt hål i körbanan.",
                Category.STREETS,
                57.71681,
                11.99719,
                UUID.randomUUID(),
                goteborg,
                CaseReporterTest.ANNA,
                road);
    }

    @Test
    void aStateRoadGoesToTrafikverketWithTheRoad() {
        CaseMessage message = CaseMessages.of(onRoad(new Road(RoadOwner.STATE, "E20")));

        assertThat(message.recipient()).isEqualTo("trafikverket@kommunfix.example");
        assertThat(message.recipientName()).isEqualTo("Trafikverket");
        assertThat(message.municipalityName()).isEqualTo("Göteborg");
        assertThat(message.roadOwner()).isEqualTo("STATE");
        assertThat(message.roadNumber()).isEqualTo("E20");
    }

    @Test
    void aPrivateRoadGoesToTheMunicipalityWithTheOwner() {
        CaseMessage message = CaseMessages.of(onRoad(new Road(RoadOwner.PRIVATE, null)));

        assertThat(message.recipient()).isEqualTo("kommun-1480@kommunfix.example");
        assertThat(message.recipientName()).isEqualTo("Göteborg");
        assertThat(message.roadOwner()).isEqualTo("PRIVATE");
        assertThat(message.roadNumber()).isNull();
    }

    @Test
    void withoutARoadTheMessageHasNoRoad() {
        CaseMessage message = CaseMessages.of(onRoad(null));

        assertThat(message.recipient()).isEqualTo("kommun-1480@kommunfix.example");
        assertThat(message.recipientName()).isEqualTo("Göteborg");
        assertThat(message.roadOwner()).isNull();
        assertThat(message.roadNumber()).isNull();
    }
}
