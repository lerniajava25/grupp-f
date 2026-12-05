package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

/**
 * The real Google GenAI client and Spring AI chat model, pointed at a local HTTP stub instead of
 * Gemini: CI never calls Gemini.
 */
class GeminiHttpStubTest {

    private static final String API_KEY = "test-key-not-real";
    private static final String MODEL = "gemini-stub-model";
    private static final String ANSWER =
            "{\"title\":\"Klotter på vägg\",\"description\":\"Klotter på en husvägg.\","
                    + "\"category\":\"Klotter och skadegörelse\",\"isIssue\":true}";

    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> apiKeys = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private volatile int status = 200;
    private volatile boolean slow;
    private HttpServer server;
    private ChatModel chatModel;
    private GeminiImageAnalyzer analyzer;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void stopStub() throws Exception {
        release.countDown();
        if (analyzer != null) {
            analyzer.close();
        }
        if (chatModel instanceof AutoCloseable closeable) {
            closeable.close();
        }
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        paths.add(exchange.getRequestURI().getPath());
        apiKeys.add(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
        bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        if (slow) {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        String body =
                status == 200
                        ? "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":"
                                + quote(ANSWER)
                                + "}]},\"finishReason\":\"STOP\",\"index\":0}]}"
                        : "{\"error\":{\"code\":429,\"message\":\"Quota exceeded\","
                                + "\"status\":\"RESOURCE_EXHAUSTED\"}}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        } catch (IOException e) {
            // the client gave up (timeout test)
        }
        exchange.close();
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void connect(Duration timeout) {
        AiProperties properties = new AiProperties(API_KEY, MODEL, timeout);
        String baseUrl = "http://localhost:" + server.getAddress().getPort() + "/";
        chatModel = GeminiClients.chatModel(properties, baseUrl);
        analyzer =
                new GeminiImageAnalyzer(
                        chatModel, new MetadataStripper(), MODEL, properties.timeout());
    }

    @Test
    void sendsTheStrippedImageToTheConfiguredModelAndParsesTheAnswer() {
        connect(Duration.ofSeconds(10));
        byte[] original = MetadataStripperTest.fixture("jpeg-with-gps.jpg");
        byte[] stripped = new MetadataStripper().strip(original, "image/jpeg").orElseThrow();

        Optional<CaseSuggestion> suggestion = analyzer.analyze(original, "image/jpeg");

        assertThat(suggestion)
                .contains(
                        new CaseSuggestion(
                                "Klotter på vägg",
                                "Klotter på en husvägg.",
                                Category.GRAFFITI,
                                true));
        assertThat(paths).singleElement().asString().endsWith(MODEL + ":generateContent");
        assertThat(apiKeys).containsExactly(API_KEY);
        String body = bodies.getFirst();
        Base64.Encoder base64 = Base64.getEncoder();
        assertThat(body).contains(base64.encodeToString(stripped));
        assertThat(body).doesNotContain(base64.encodeToString(original));
        assertThat(body).contains("application/json");
    }

    @Test
    void quotaErrorGivesNoSuggestionWithoutRetrying() {
        status = 429;
        connect(Duration.ofSeconds(10));

        Optional<CaseSuggestion> suggestion =
                analyzer.analyze(
                        MetadataStripperTest.fixture("jpeg-without-exif.jpg"), "image/jpeg");

        assertThat(suggestion).isEmpty();
        assertThat(paths).hasSize(1);
    }

    @Test
    void aSlowGeminiTimesOutWithNoSuggestion() {
        slow = true;
        connect(Duration.ofMillis(500));

        long start = System.nanoTime();
        Optional<CaseSuggestion> suggestion =
                analyzer.analyze(
                        MetadataStripperTest.fixture("jpeg-without-exif.jpg"), "image/jpeg");

        assertThat(suggestion).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }
}
