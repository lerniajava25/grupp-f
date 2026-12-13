package se.kommunfix;

import java.net.HttpCookie;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * A minimal browser for tests over real HTTP: {@link RestTestClient} keeps no cookies, a browser
 * does. Keeps every cookie by name and path, sends it only to matching paths (as a browser does
 * with {@code Path=/api/cases/<id>}), drops it on {@code Max-Age=0}, and, like the frontend, sends
 * the {@code XSRF-TOKEN} cookie back as the {@code X-XSRF-TOKEN} header on unsafe requests.
 */
public final class TestBrowser {

    private final RestTestClient http;
    private final Map<String, HttpCookie> jar = new LinkedHashMap<>();
    private boolean sendCsrfHeader = true;
    private List<String> lastSetCookies = List.of();

    public TestBrowser(RestTestClient http) {
        this.http = http;
    }

    /** Stop sending the CSRF header (to prove a request is refused without it). */
    public TestBrowser withoutCsrfHeader() {
        sendCsrfHeader = false;
        return this;
    }

    public EntityExchangeResult<JsonNode> get(String path) {
        EntityExchangeResult<JsonNode> result =
                http.get()
                        .uri(path)
                        .headers(headers -> addCookies(headers, path, false))
                        .exchange()
                        .returnResult(JsonNode.class);
        remember(result);
        return result;
    }

    public EntityExchangeResult<JsonNode> post(String path) {
        EntityExchangeResult<JsonNode> result =
                http.post()
                        .uri(path)
                        .headers(headers -> addCookies(headers, path, true))
                        .exchange()
                        .returnResult(JsonNode.class);
        remember(result);
        return result;
    }

    public EntityExchangeResult<JsonNode> post(String path, String json) {
        EntityExchangeResult<JsonNode> result =
                http.post()
                        .uri(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .headers(headers -> addCookies(headers, path, true))
                        .body(json)
                        .exchange()
                        .returnResult(JsonNode.class);
        remember(result);
        return result;
    }

    /** The value of a cookie the browser holds, or null. */
    public String cookie(String name) {
        return jar.values().stream()
                .filter(c -> c.getName().equals(name))
                .map(HttpCookie::getValue)
                .findFirst()
                .orElse(null);
    }

    /** The raw Set-Cookie headers of the last response (to check attributes). */
    public List<String> lastSetCookies() {
        return lastSetCookies;
    }

    /** The raw Set-Cookie header of the last response for one cookie, or null. */
    public String lastSetCookie(String name) {
        return lastSetCookies.stream()
                .filter(header -> header.startsWith(name + "="))
                .findFirst()
                .orElse(null);
    }

    /** Fetches a CSRF token, as the frontend does at start. */
    public TestBrowser fetchCsrfToken() {
        get("/api/auth/csrf");
        return this;
    }

    private void addCookies(HttpHeaders headers, String path, boolean unsafe) {
        String cookies =
                jar.values().stream()
                        .filter(c -> pathMatches(c.getPath(), path))
                        .map(c -> c.getName() + "=" + c.getValue())
                        .collect(Collectors.joining("; "));
        if (!cookies.isEmpty()) {
            headers.add(HttpHeaders.COOKIE, cookies);
        }
        String token = cookie("XSRF-TOKEN");
        if (unsafe && sendCsrfHeader && token != null) {
            headers.add("X-XSRF-TOKEN", token);
        }
    }

    private static boolean pathMatches(String cookiePath, String requestPath) {
        String path = requestPath.split("\\?", 2)[0];
        if (cookiePath == null || cookiePath.equals("/")) {
            return true;
        }
        return path.equals(cookiePath) || path.startsWith(cookiePath + "/");
    }

    private void remember(EntityExchangeResult<JsonNode> result) {
        List<String> headers = result.getResponseHeaders().get(HttpHeaders.SET_COOKIE);
        lastSetCookies = headers == null ? List.of() : new ArrayList<>(headers);
        for (String header : lastSetCookies) {
            for (HttpCookie cookie : HttpCookie.parse(header)) {
                String key = cookie.getName() + "|" + cookie.getPath();
                if (cookie.getMaxAge() == 0 || cookie.getValue().isEmpty()) {
                    jar.remove(key);
                } else {
                    jar.put(key, cookie);
                }
            }
        }
    }
}
