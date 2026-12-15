package se.kommunfix.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class RateLimitFilterTest {

    private final MutableClock clock = new MutableClock();
    private final RateLimitFilter filter =
            new RateLimitFilter(
                    new RateLimitProperties(2, 1),
                    new SlidingWindowRateLimiter(Duration.ofMinutes(1), clock));
    private final AtomicInteger passed = new AtomicInteger();
    private final FilterChain chain = (request, response) -> passed.incrementAndGet();

    private MockHttpServletResponse send(String method, String path, String cfIp, String remote)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(remote);
        if (cfIp != null) {
            request.addHeader("CF-Connecting-IP", cfIp);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private MockHttpServletResponse analyze(String cfIp) throws Exception {
        return send("POST", "/api/images/analyze", cfIp, "10.0.0.1");
    }

    @Test
    void imageAnalysisIsLimitedPerMinute() throws Exception {
        assertThat(analyze(null).getStatus()).isEqualTo(200);
        assertThat(analyze(null).getStatus()).isEqualTo(200);

        MockHttpServletResponse refused = analyze(null);
        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(passed).hasValue(2);
        assertThat(refused.getContentType()).isEqualTo("application/problem+json");
        assertThat(refused.getHeader("Retry-After")).isEqualTo("60");

        JsonNode body = JsonMapper.builder().build().readTree(refused.getContentAsString());
        assertThat(body.path("title").asString()).isEqualTo("För många försök, vänta en stund");
        assertThat(body.path("status").asInt()).isEqualTo(429);
        assertThat(body.path("instance").asString()).isEqualTo("/api/images/analyze");
        assertThat(body.path("detail").asString()).isNotBlank();
        assertThat(refused.getContentAsString()).doesNotContain("10.0.0.1");
    }

    @Test
    void caseCreationHasItsOwnLimit() throws Exception {
        analyze(null);
        analyze(null);
        assertThat(send("POST", "/api/cases", null, "10.0.0.1").getStatus()).isEqualTo(200);
        assertThat(send("POST", "/api/cases", null, "10.0.0.1").getStatus()).isEqualTo(429);
    }

    @Test
    void retryAfterIsRoundedUpToWholeSeconds() throws Exception {
        send("POST", "/api/cases", null, "10.0.0.1");
        clock.advance(Duration.ofMillis(30_500));
        assertThat(send("POST", "/api/cases", null, "10.0.0.1").getHeader("Retry-After"))
                .isEqualTo("30");
        clock.advance(Duration.ofMillis(29_000));
        assertThat(send("POST", "/api/cases", null, "10.0.0.1").getHeader("Retry-After"))
                .isEqualTo("1");
    }

    @Test
    void theClientIsCloudflaresConnectingIpWhenPresent() throws Exception {
        analyze("203.0.113.7");
        analyze("203.0.113.7");
        assertThat(analyze("203.0.113.7").getStatus()).isEqualTo(429);
        assertThat(analyze("203.0.113.8").getStatus())
                .as("another visitor behind the same tunnel")
                .isEqualTo(200);
    }

    @Test
    void withoutCloudflareTheClientIsTheRemoteAddress() throws Exception {
        send("POST", "/api/cases", null, "10.0.0.1");
        assertThat(send("POST", "/api/cases", null, "10.0.0.1").getStatus()).isEqualTo(429);
        assertThat(send("POST", "/api/cases", null, "10.0.0.2").getStatus()).isEqualTo(200);
        assertThat(send("POST", "/api/cases", " ", "10.0.0.3").getStatus())
                .as("a blank header counts as missing")
                .isEqualTo(200);
    }

    @Test
    void anEncodedOrUntidyPathCountsAsTheSameEndpoint() throws Exception {
        send("POST", "/api/cases", null, "10.0.0.1");
        for (String path : new String[] {"/api/%63ases", "/api/cases;x=1", "//api/cases"}) {
            assertThat(send("POST", path, null, "10.0.0.1").getStatus()).as(path).isEqualTo(429);
        }
    }

    @Test
    void otherRequestsAreNotLimited() throws Exception {
        send("POST", "/api/cases", null, "10.0.0.1");
        String id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
        for (int i = 0; i < 5; i++) {
            assertThat(send("GET", "/api/cases/" + id, null, "10.0.0.1").getStatus())
                    .isEqualTo(200);
            assertThat(send("POST", "/api/cases/" + id + "/submit", null, "10.0.0.1").getStatus())
                    .isEqualTo(200);
            assertThat(send("GET", "/api/cases", null, "10.0.0.1").getStatus()).isEqualTo(200);
            assertThat(send("POST", "/api/municipalities/lookup", null, "10.0.0.1").getStatus())
                    .isEqualTo(200);
            assertThat(send("GET", "/api/images/" + id, null, "10.0.0.1").getStatus())
                    .isEqualTo(200);
        }
    }
}
