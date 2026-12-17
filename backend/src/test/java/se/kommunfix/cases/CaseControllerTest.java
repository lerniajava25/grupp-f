package se.kommunfix.cases;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityResponse;
import se.kommunfix.user.SecurityConfiguration;
import tools.jackson.databind.json.JsonMapper;

/**
 * The case API over MockMvc: status codes, validation, problem bodies and the Location header.
 * {@link CaseService} is a mock, so no database is needed.
 */
@WebMvcTest(controllers = CaseController.class)
@Import(SecurityConfiguration.class)
class CaseControllerTest {

    private static final String URL = "/api/cases";
    private static final UUID ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String IMAGE_KEY = "00000000-0000-4000-8000-000000000001";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private MockMvc mvc;
    @MockitoBean private CaseService service;

    @BeforeEach
    void resetMock() {
        reset(service);
    }

    private static CaseResponse storedCase() {
        return new CaseResponse(
                ID,
                "Trasig gatlykta",
                Category.STREET_LIGHTING,
                "Lyktan vid gångvägen lyser inte.",
                57.7066,
                11.9668,
                UUID.fromString(IMAGE_KEY),
                CaseStatus.DRAFT,
                Instant.parse("2026-12-05T10:15:30.123456Z"),
                new MunicipalityResponse("1480", "Göteborg"));
    }

    /** A valid request body; each test may change it. */
    private static Map<String, Object> validBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", "Trasig gatlykta");
        body.put("category", "Gatubelysning");
        body.put("description", "Lyktan vid gångvägen lyser inte.");
        body.put("latitude", 57.7066);
        body.put("longitude", 11.9668);
        body.put("imageKey", IMAGE_KEY);
        body.put("reporter", validReporter());
        return body;
    }

    /** A valid reporter with every field, the optional ones included. */
    private static Map<String, Object> validReporter() {
        Map<String, Object> reporter = new LinkedHashMap<>();
        reporter.put("firstName", "Anna");
        reporter.put("lastName", "Andersson");
        reporter.put("email", "anna.andersson@example.se");
        reporter.put("phone", "070-123 45 67");
        reporter.put("address", "Storgatan 1, 411 01 Göteborg");
        return reporter;
    }

    /** Three 60-letter labels, then {@code end}: an address of 64 + 1 + 183 + end letters. */
    private static String longDomain(String end) {
        return ("d".repeat(60) + ".").repeat(3) + end;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> reporterOf(Map<String, Object> body) {
        return (Map<String, Object>) body.get("reporter");
    }

    private static Map<String, Object> bodyWith(Consumer<Map<String, Object>> change) {
        Map<String, Object> body = validBody();
        change.accept(body);
        return body;
    }

    private ResultActions postJson(String json) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions postBody(Map<String, Object> body) throws Exception {
        return postJson(JSON.writeValueAsString(body));
    }

    private static void problem(ResultActions result, int status, String title, String instance)
            throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").isString())
                .andExpect(jsonPath("$.instance").value(instance));
    }

    // ---------------------------------------------------------------- POST: success

    @Test
    void createReturns201WithLocationAndTheCase() throws Exception {
        when(service.create(any(), any())).thenReturn(new CreatedCase(storedCase(), null));

        postBody(validBody())
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/cases/" + ID))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(ID.toString()))
                .andExpect(jsonPath("$.title").value("Trasig gatlykta"))
                .andExpect(jsonPath("$.category").value("Gatubelysning"))
                .andExpect(jsonPath("$.description").value("Lyktan vid gångvägen lyser inte."))
                .andExpect(jsonPath("$.latitude").value(57.7066))
                .andExpect(jsonPath("$.longitude").value(11.9668))
                .andExpect(jsonPath("$.imageKey").value(IMAGE_KEY))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-05T10:15:30.123456Z"))
                .andExpect(jsonPath("$.municipality.code").value("1480"))
                .andExpect(jsonPath("$.municipality.name").value("Göteborg"))
                .andExpect(jsonPath("$.municipality.contactEmail").doesNotExist());
    }

    @Test
    void theServiceGetsExactlyWhatTheClientSent() throws Exception {
        when(service.create(any(), any())).thenReturn(new CreatedCase(storedCase(), null));

        postBody(validBody()).andExpect(status().isCreated());

        verify(service)
                .create(
                        eq(
                                new CreateCaseRequest(
                                        "Trasig gatlykta",
                                        "Gatubelysning",
                                        "Lyktan vid gångvägen lyser inte.",
                                        57.7066,
                                        11.9668,
                                        IMAGE_KEY,
                                        new ReporterRequest(
                                                "Anna",
                                                "Andersson",
                                                "anna.andersson@example.se",
                                                "070-123 45 67",
                                                "Storgatan 1, 411 01 Göteborg"))),
                        any());
    }

    @Test
    void phoneAndAddressAreOptional() throws Exception {
        when(service.create(any(), any())).thenReturn(new CreatedCase(storedCase(), null));
        Map<String, Object> body = validBody();
        reporterOf(body).remove("phone");
        reporterOf(body).remove("address");

        postBody(body).andExpect(status().isCreated());

        verify(service)
                .create(
                        eq(
                                new CreateCaseRequest(
                                        "Trasig gatlykta",
                                        "Gatubelysning",
                                        "Lyktan vid gångvägen lyser inte.",
                                        57.7066,
                                        11.9668,
                                        IMAGE_KEY,
                                        new ReporterRequest(
                                                "Anna",
                                                "Andersson",
                                                "anna.andersson@example.se",
                                                null,
                                                null))),
                        any());
    }

    @Test
    void theResponseNeverContainsTheReporter() throws Exception {
        when(service.create(any(), any())).thenReturn(new CreatedCase(storedCase(), null));

        postBody(validBody())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reporter").doesNotExist())
                .andExpect(content().string(not(containsString("anna.andersson"))));
    }

    @Test
    void valuesExactlyAtTheLimitsAreAccepted() throws Exception {
        when(service.create(any(), any())).thenReturn(new CreatedCase(storedCase(), null));

        postBody(
                        bodyWith(b -> {
                            b.put("title", "t".repeat(100));
                            b.put("description", "d".repeat(1000));
                            b.put("latitude", -90);
                            b.put("longitude", 180);
                            reporterOf(b).put("firstName", "f".repeat(100));
                            reporterOf(b).put("lastName", "l".repeat(100));
                            reporterOf(b).put("email", "e".repeat(64) + "@" + longDomain("ddd.se"));
                            reporterOf(b).put("phone", "+".repeat(1) + "4".repeat(29));
                            reporterOf(b).put("address", "a".repeat(200));
                        }))
                .andExpect(status().isCreated());
    }

    // ---------------------------------------------------------------- POST: 400 invalid fields

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(
            nullValues = "MISSING",
            value = {
                "title, MISSING",
                "title, ''",
                "title, '   '",
                "title, TOO_LONG_100",
                "category, MISSING",
                "category, ''",
                "description, MISSING",
                "description, '  '",
                "description, TOO_LONG_1000",
                "latitude, MISSING",
                "latitude, 90.000001",
                "latitude, -90.5",
                "longitude, MISSING",
                "longitude, 180.5",
                "longitude, -181",
                "imageKey, MISSING",
                "imageKey, not-a-uuid",
                "imageKey, 1-1-1-1-1",
            })
    void anInvalidFieldIs400AndNamesTheField(String field, String value) throws Exception {
        Map<String, Object> body = validBody();
        if (value == null) {
            body.remove(field);
        } else if (value.equals("TOO_LONG_100")) {
            body.put(field, "x".repeat(101));
        } else if (value.equals("TOO_LONG_1000")) {
            body.put(field, "x".repeat(1001));
        } else if (field.equals("latitude") || field.equals("longitude")) {
            body.put(field, Double.parseDouble(value));
        } else {
            body.put(field, value);
        }

        ResultActions result = postBody(body);

        problem(result, 400, "Ogiltigt ärende", URL);
        result.andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0]").value(field));
        verifyNoInteractions(service);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(
            nullValues = "MISSING",
            value = {
                "firstName, MISSING",
                "firstName, '  '",
                "firstName, TOO_LONG_100",
                "firstName, 'Anna\\nBcc: x@example.se'",
                "lastName, MISSING",
                "lastName, ''",
                "lastName, TOO_LONG_100",
                "email, MISSING",
                "email, ''",
                "email, anna",
                "email, anna@",
                "email, '@example.se'",
                "email, 'anna@example'",
                "email, 'anna andersson@example.se'",
                "email, 'anna@example.se, eva@example.se'",
                "email, '\"anna\"@example.se'",
                "email, TOO_LONG_EMAIL",
                "phone, '12'",
                "phone, 'ring mig'",
                "phone, TOO_LONG_31",
                "address, TOO_LONG_200",
                "address, 'Storgatan 1\\r\\nTo: x'",
            })
    void anInvalidReporterFieldIs400AndNamesTheNestedField(String field, String value)
            throws Exception {
        Map<String, Object> body = validBody();
        Map<String, Object> reporter = reporterOf(body);
        if (value == null) {
            reporter.remove(field);
        } else if (value.equals("TOO_LONG_100")) {
            reporter.put(field, "x".repeat(101));
        } else if (value.equals("TOO_LONG_200")) {
            reporter.put(field, "x".repeat(201));
        } else if (value.equals("TOO_LONG_31")) {
            reporter.put(field, "1".repeat(31));
        } else if (value.equals("TOO_LONG_EMAIL")) {
            reporter.put(field, "e".repeat(64) + "@" + longDomain("dddd.se"));
        } else {
            reporter.put(field, value.replace("\\n", "\n").replace("\\r", "\r"));
        }

        ResultActions result = postBody(body);

        problem(result, 400, "Ogiltigt ärende", URL);
        result.andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0]").value("reporter." + field));
        verifyNoInteractions(service);
    }

    @Test
    void aMissingReporterIs400AndNamesIt() throws Exception {
        Map<String, Object> body = validBody();
        body.remove("reporter");

        ResultActions result = postBody(body);

        problem(result, 400, "Ogiltigt ärende", URL);
        result.andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0]").value("reporter"));
        verifyNoInteractions(service);
    }

    @Test
    void problemsNeverEchoTheReportersDetails() throws Exception {
        Map<String, Object> body = validBody();
        reporterOf(body).put("email", "anna.andersson@");
        reporterOf(body).put("phone", "Storgatan");

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString("anna.andersson"))))
                .andExpect(content().string(not(containsString("Storgatan"))));
    }

    @Test
    void aNullCoordinateIsRejectedNotTurnedIntoZero() throws Exception {
        Map<String, Object> body = validBody();
        body.put("latitude", null);

        ResultActions result = postBody(body);

        problem(result, 400, "Ogiltigt ärende", URL);
        result.andExpect(jsonPath("$.fields[0]").value("latitude"));
        verifyNoInteractions(service);
    }

    @Test
    void allInvalidFieldsAreListedOnceAndSorted() throws Exception {
        ResultActions result = postJson("{\"title\":\"\"}");

        problem(result, 400, "Ogiltigt ärende", URL);
        result.andExpect(
                jsonPath("$.fields")
                        .value(
                                contains(
                                        "category",
                                        "description",
                                        "imageKey",
                                        "latitude",
                                        "longitude",
                                        "reporter",
                                        "title")));
    }

    @Test
    void anUnknownCategoryIs400AndNamesTheCategoryField() throws Exception {
        when(service.create(any(), any())).thenThrow(new UnknownCategoryException());

        ResultActions result = postBody(bodyWith(b -> b.put("category", "Rymdskrot")));

        problem(result, 400, "Ogiltigt ärende", URL);
        result.andExpect(jsonPath("$.fields.length()").value(1))
                .andExpect(jsonPath("$.fields[0]").value("category"));
    }

    @Test
    void aPositionInNoMunicipalityIs400AndNamesLatitudeAndLongitude() throws Exception {
        when(service.create(any(), any()))
                .thenThrow(new PositionOutsideMunicipalityException(false));

        ResultActions result = postBody(validBody());

        problem(result, 400, "Ogiltigt ärende", URL);
        result.andExpect(jsonPath("$.fields.length()").value(2))
                .andExpect(jsonPath("$.fields[0]").value("latitude"))
                .andExpect(jsonPath("$.fields[1]").value("longitude"));
    }

    @Test
    void problemsNeverEchoTheClientsInput() throws Exception {
        String personal = "Anna Andersson Storgatan 1 " + "x".repeat(100);

        postBody(bodyWith(b -> b.put("title", personal)))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString("Anna"))))
                .andExpect(content().string(not(containsString("Storgatan"))));
    }

    // ---------------------------------------------------------------- POST: 400 unreadable body

    @Test
    void malformedJsonIs400() throws Exception {
        problem(postJson("{\"title\": "), 400, "Ogiltig begäran", URL);
        verifyNoInteractions(service);
    }

    @Test
    void aMissingBodyIs400() throws Exception {
        problem(
                mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)),
                400,
                "Ogiltig begäran",
                URL);
        verifyNoInteractions(service);
    }

    @Test
    void aWrongJsonTypeIs400AndDoesNotEchoTheValue() throws Exception {
        ResultActions result = postBody(bodyWith(b -> b.put("latitude", "Storgatan")));

        problem(result, 400, "Ogiltig begäran", URL);
        result.andExpect(content().string(not(containsString("Storgatan"))));
        verifyNoInteractions(service);
    }

    // ---------------------------------------------------------------- GET

    @Test
    void getReturnsTheCase() throws Exception {
        when(service.get(eq(ID), any())).thenReturn(storedCase());

        mvc.perform(get(URL + "/" + ID))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(ID.toString()))
                .andExpect(jsonPath("$.category").value("Gatubelysning"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-05T10:15:30.123456Z"));
    }

    @Test
    void getOfAnUnknownIdIs404() throws Exception {
        when(service.get(eq(ID), any())).thenThrow(new CaseNotFoundException());

        problem(mvc.perform(get(URL + "/" + ID)), 404, "Ärendet finns inte", URL + "/" + ID);
    }

    @Test
    void getOfAnIdThatIsNotAUuidIs400WithoutEchoingIt() throws Exception {
        ResultActions result = mvc.perform(get(URL + "/anna-andersson"));

        problem(result, 400, "Ogiltigt id", URL);
        result.andExpect(content().string(not(containsString("anna"))));
        verifyNoInteractions(service);
    }
}
