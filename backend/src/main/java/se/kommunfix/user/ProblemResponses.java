package se.kommunfix.user;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Problem responses written by the security filters, before Spring MVC runs (so no exception
 * handler can write them). Fixed text only: never a path, a header or any other client input.
 */
final class ProblemResponses {

    static void write(HttpServletResponse response, int status, String title, String detail)
            throws IOException {
        byte[] body =
                ("{\"type\":\"about:blank\",\"title\":\""
                                + title
                                + "\",\"status\":"
                                + status
                                + ",\"detail\":\""
                                + detail
                                + "\"}")
                        .getBytes(StandardCharsets.UTF_8);
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }

    private ProblemResponses() {}
}
