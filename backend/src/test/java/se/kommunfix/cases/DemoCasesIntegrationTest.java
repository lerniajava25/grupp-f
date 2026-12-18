package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestAccounts;
import se.kommunfix.TestBrowser;
import tools.jackson.databind.JsonNode;

/**
 * KOMMUNFIX_DEMO_CASES=true: the start creates four cases that need attention, one per failure
 * reason, and staff see them in Personal. A second start creates nothing.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "kommunfix.demo.cases=true")
@AutoConfigureRestTestClient
class DemoCasesIntegrationTest {

    private static final String COUNT =
            "select count(*) from cases where reporter_email like 'demo-%@kommunfix.example'";

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private DemoCases demoCases;

    private int demoCases() {
        return jdbc.queryForObject(COUNT, Integer.class);
    }

    /** The demo cases in the staff list, by their failure reason. */
    private Map<String, JsonNode> byFailure(TestBrowser staff) {
        List<String> ids =
                jdbc.queryForList(
                        "select id::text from cases"
                                + " where reporter_email like 'demo-%@kommunfix.example'",
                        String.class);
        Map<String, JsonNode> found = new HashMap<>();
        for (JsonNode entry : staff.get("/api/staff/cases/needs-attention").getResponseBody()) {
            if (ids.contains(entry.get("id").asString())) {
                found.put(entry.get("lastFailure").asString(), entry);
            }
        }
        return found;
    }

    @Test
    void theStartCreatesExactlyFourCasesThatNeedAttention() {
        assertThat(demoCases()).isEqualTo(4);
        assertThat(jdbc.queryForObject(COUNT + " and status = 'NEEDS_ATTENTION'", Integer.class))
                .isEqualTo(4);
        assertThat(
                        jdbc.queryForList(
                                "select reporter_email from cases where reporter_email like"
                                        + " 'demo-%@kommunfix.example' order by reporter_email",
                                String.class))
                .containsExactly(
                        "demo-1@kommunfix.example",
                        "demo-2@kommunfix.example",
                        "demo-3@kommunfix.example",
                        "demo-4@kommunfix.example");
    }

    @Test
    void aSecondStartCreatesNothing() throws Exception {
        demoCases.run(new DefaultApplicationArguments());
        demoCases.run(new DefaultApplicationArguments());

        assertThat(demoCases()).isEqualTo(4);
    }

    @Test
    void staffSeeEachCaseWithItsReasonInDifferentMunicipalities() {
        Map<String, JsonNode> cases = byFailure(TestAccounts.staff(http, jdbc, encoder));

        assertThat(cases.keySet())
                .containsExactlyInAnyOrder(
                        "RECIPIENT_REJECTED",
                        "ATTEMPTS_EXHAUSTED",
                        "IMAGE_MISSING",
                        "NO_MUNICIPALITY");
        assertThat(cases.get("RECIPIENT_REJECTED").get("attemptsStarted").asInt()).isEqualTo(1);
        assertThat(cases.get("ATTEMPTS_EXHAUSTED").get("attemptsStarted").asInt()).isEqualTo(5);
        assertThat(cases.get("NO_MUNICIPALITY").get("municipality").isNull()).isTrue();
        assertThat(cases.get("NO_MUNICIPALITY").get("reason").asString())
                .isEqualTo("NO_MUNICIPALITY");
        List<String> municipalities =
                List.of(
                        cases.get("RECIPIENT_REJECTED").get("municipality").get("name").asString(),
                        cases.get("ATTEMPTS_EXHAUSTED").get("municipality").get("name").asString(),
                        cases.get("IMAGE_MISSING").get("municipality").get("name").asString());
        assertThat(municipalities).doesNotHaveDuplicates();
        for (JsonNode entry : cases.values()) {
            assertThat(entry.get("title").asString()).isNotBlank();
            assertThat(entry.toString()).doesNotContain("@kommunfix.example");
        }
    }

    @Test
    void sendingTheCaseWithoutAMunicipalityAgainIs409() {
        TestBrowser staff = TestAccounts.staff(http, jdbc, encoder);
        String id = byFailure(staff).get("NO_MUNICIPALITY").get("id").asString();

        EntityExchangeResult<JsonNode> resent = staff.post("/api/staff/cases/" + id + "/resend");

        assertThat(resent.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(resent.getResponseBody().get("title").asString())
                .isEqualTo("Ärendet kan inte skickas igen");
        assertThat(resent.getResponseBody().get("reason").asString()).isEqualTo("NO_MUNICIPALITY");
    }
}
