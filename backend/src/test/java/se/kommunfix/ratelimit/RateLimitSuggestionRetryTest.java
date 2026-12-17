package se.kommunfix.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** "Kör AI igen" (POST /api/images/{objectKey}/suggestion) counts toward the analysis limit. */
class RateLimitSuggestionRetryTest {

    private static final String RETRY =
            "/api/images/00000000-0000-4000-8000-000000000001/suggestion";

    private final MutableClock clock = new MutableClock();
    private final RateLimitFilter filter =
            new RateLimitFilter(
                    new RateLimitProperties(2, 1),
                    new SlidingWindowRateLimiter(Duration.ofMinutes(1), clock));
    private final AtomicInteger passed = new AtomicInteger();
    private final FilterChain chain = (request, response) -> passed.incrementAndGet();

    private int send(String method, String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response.getStatus();
    }

    @Test
    void retriesAreLimitedLikeAnalyses() throws Exception {
        assertThat(send("POST", RETRY)).isEqualTo(200);
        assertThat(send("POST", RETRY)).isEqualTo(200);
        assertThat(send("POST", RETRY)).isEqualTo(429);
        assertThat(passed).hasValue(2);
    }

    @Test
    void retriesAndUploadsShareOneLimit() throws Exception {
        assertThat(send("POST", "/api/images/analyze")).isEqualTo(200);
        assertThat(send("POST", RETRY)).isEqualTo(200);

        assertThat(send("POST", "/api/images/analyze")).isEqualTo(429);
        assertThat(send("POST", RETRY)).isEqualTo(429);
    }

    @Test
    void anEncodedPathCountsAsTheSameEndpoint() throws Exception {
        send("POST", RETRY);
        send("POST", RETRY);

        assertThat(send("POST", RETRY.replace("suggestion", "%73uggestion"))).isEqualTo(429);
    }

    @Test
    void viewingAStoredImageIsNotLimited() throws Exception {
        String view = "/api/images/00000000-0000-4000-8000-000000000001";
        for (int i = 0; i < 5; i++) {
            assertThat(send("GET", view)).isEqualTo(200);
        }
        assertThat(send("GET", RETRY)).isEqualTo(200);
    }
}
