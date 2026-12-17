package se.kommunfix.user;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.security.web.firewall.RequestRejectedHandler;

/**
 * Answers a request that Spring Security's firewall refused (an encoded slash, period, percent sign
 * or null byte in the URL, …) with the same kind of 400 problem response as every other invalid
 * request. The body is fixed text: the path is client input and is never echoed, not even as {@code
 * instance}. Nothing is logged.
 */
final class ProblemRequestRejectedHandler implements RequestRejectedHandler {

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            RequestRejectedException requestRejectedException)
            throws IOException {
        ProblemResponses.write(response, 400, "Ogiltig begäran", "The request URL is not allowed.");
    }
}
