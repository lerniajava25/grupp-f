package se.kommunfix.user;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.security.web.firewall.RequestRejectedHandler;

/**
 * Answers a request that Spring Security's firewall refused (an encoded slash, period, percent sign
 * or null byte in the URL, …) with the same kind of 400 problem response as every other invalid
 * request. The body is fixed text: the path is client input and is never echoed, not even as {@code
 * instance}. Nothing is logged.
 */
final class ProblemRequestRejectedHandler implements RequestRejectedHandler {

    private static final byte[] BODY =
            """
            {"type":"about:blank","title":"Ogiltig begäran","status":400,\
            "detail":"The request URL is not allowed."}\
            """
                    .getBytes(StandardCharsets.UTF_8);

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            RequestRejectedException requestRejectedException)
            throws IOException {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentLength(BODY.length);
        response.getOutputStream().write(BODY);
    }
}
