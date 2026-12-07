package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Failures are logged with the root cause class, the HTTP status and Google's error code and
 * message; successes with the call duration. Never the key or image data. Gemini is a local stub.
 */
@ExtendWith(OutputCaptureExtension.class)
class GeminiErrorLoggingTest {

    /** Low-entropy placeholder, so secret scanners see no credential. */
    private static final String CONFIGURED = "never-logged-placeholder";

    /** Shaped like a Google API key ("AIza" + 35 characters); built at runtime, not a literal. */
    private static final String GOOGLE_SHAPED = "AIza" + "x".repeat(35);

    private HttpServer server;
    private volatile int status;
    private volatile String body;
    private ChatModel chatModel;
    private GeminiImageAnalyzer analyzer;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    exchange.getRequestBody().readAllBytes();
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        server.start();
        AiProperties properties =
                new AiProperties(CONFIGURED, "gemini-stub", Duration.ofSeconds(10));
        chatModel =
                GeminiClients.chatModel(
                        properties, "http://localhost:" + server.getAddress().getPort() + "/");
        analyzer =
                new GeminiImageAnalyzer(
                        chatModel, new MetadataStripper(), "gemini-stub", properties.timeout());
    }

    @AfterEach
    void stop() throws Exception {
        analyzer.close();
        if (chatModel instanceof AutoCloseable closeable) {
            closeable.close();
        }
        server.stop(0);
    }

    private void analyze() {
        analyzer.analyze(MetadataStripperTest.fixture("jpeg-with-gps.jpg"), "image/jpeg");
    }

    @Test
    void quotaErrorsLogStatusGoogleCodeAndMessage(CapturedOutput output) {
        status = 429;
        body =
                "{\"error\":{\"code\":429,\"message\":\"Quota exceeded for metric"
                        + " generate_content_free_tier_requests\",\"status\":\"RESOURCE_EXHAUSTED\"}}";

        analyze();

        assertThat(output)
                .contains("Gemini analysis failed after")
                .contains("ClientException")
                .contains("HTTP 429")
                .contains("RESOURCE_EXHAUSTED")
                .contains("Quota exceeded for metric generate_content_free_tier_requests")
                .doesNotContain(CONFIGURED);
    }

    @Test
    void anInvalidKeyErrorNeverEchoesAKey(CapturedOutput output) {
        status = 400;
        body =
                "{\"error\":{\"code\":400,\"message\":\"API key not valid: "
                        + GOOGLE_SHAPED
                        + "\",\"status\":\"INVALID_ARGUMENT\"}}";

        analyze();

        assertThat(output)
                .contains("HTTP 400")
                .contains("INVALID_ARGUMENT")
                .contains("API key not valid")
                .doesNotContain(GOOGLE_SHAPED)
                .doesNotContain(CONFIGURED);
    }

    @Test
    void successLogsTheDurationAndTheSizeSent(CapturedOutput output) {
        status = 200;
        body =
                "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":"
                        + "\"{\\\"title\\\":\\\"Hål i vägen\\\",\\\"description\\\":\\\"Ett hål.\\\","
                        + "\\\"category\\\":\\\"Gator och vägar\\\",\\\"isIssue\\\":true}\"}]},"
                        + "\"finishReason\":\"STOP\",\"index\":0}]}";

        analyze();

        assertThat(output)
                .containsPattern("Gemini answered in \\d+ ms \\(sent \\d+ bytes\\)")
                .doesNotContain(CONFIGURED);
    }
}
