package se.kommunfix.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limits how often one client may analyse an image ({@code POST /api/images/analyze}, and "Kör AI
 * igen" {@code POST /api/images/{objectKey}/suggestion} in the same count) and create a case
 * ({@code POST /api/cases}). Over the limit: 429 as a problem detail with a {@code Retry-After}
 * header, and the request never reaches the controller. Every other request passes.
 *
 * <p>The client is {@code CF-Connecting-IP}, set by Cloudflare to the visitor's address, when
 * present; otherwise the remote address. Addresses are personal data: they are never logged or
 * written to the response, and are kept in memory for one minute only.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    static final String TITLE = "För många försök, vänta en stund";
    static final String CLIENT_HEADER = "CF-Connecting-IP";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** One limited endpoint; endpoints with the same {@code name} share one count. */
    private record Rule(String method, Pattern path, String name, int limit) {}

    private final List<Rule> rules;
    private final SlidingWindowRateLimiter limiter;

    RateLimitFilter(RateLimitProperties properties, SlidingWindowRateLimiter limiter) {
        this.rules =
                List.of(
                        new Rule(
                                "POST",
                                Pattern.compile(Pattern.quote("/api/images/analyze")),
                                "image-analysis",
                                properties.imageAnalysisPerMinute()),
                        new Rule(
                                "POST",
                                Pattern.compile("/api/images/[^/]+/suggestion"),
                                "image-analysis",
                                properties.imageAnalysisPerMinute()),
                        new Rule(
                                "POST",
                                Pattern.compile(Pattern.quote("/api/cases")),
                                "case-creation",
                                properties.caseCreationPerMinute()));
        this.limiter = limiter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<Rule> rule = ruleFor(request);
        Optional<Duration> wait =
                rule.flatMap(r -> limiter.acquire(r.name() + " " + client(request), r.limit()));
        if (wait.isPresent()) {
            refuse(request, response, wait.get());
        } else {
            chain.doFilter(request, response);
        }
    }

    /**
     * Matches the decoded path without {@code ;...} and double slashes, as Spring MVC does, so that
     * {@code /api/%63ases} cannot pass by the limit.
     */
    private Optional<Rule> ruleFor(HttpServletRequest request) {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return rules.stream()
                .filter(r ->
                        r.method().equals(request.getMethod()) && r.path().matcher(path).matches())
                .findFirst();
    }

    private static String client(HttpServletRequest request) {
        String connecting = request.getHeader(CLIENT_HEADER);
        return connecting == null || connecting.isBlank()
                ? request.getRemoteAddr()
                : connecting.strip();
    }

    private static void refuse(
            HttpServletRequest request, HttpServletResponse response, Duration wait)
            throws IOException {
        long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("title", TITLE);
        problem.put("status", HttpStatus.TOO_MANY_REQUESTS.value());
        problem.put(
                "detail",
                "Too many requests from this client; try again after Retry-After seconds.");
        problem.put("instance", UrlPathHelper.defaultInstance.getPathWithinApplication(request));
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", Long.toString(seconds));
        response.setContentType("application/problem+json");
        response.getOutputStream().write(JSON.writeValueAsBytes(problem));
    }
}
