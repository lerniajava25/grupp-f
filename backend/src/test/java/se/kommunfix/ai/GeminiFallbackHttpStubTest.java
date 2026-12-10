package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

/**
 * The real Google GenAI client against a local HTTP stub (CI never calls Gemini): the configured
 * model answers 429 or 503, so it is retried twice and then the fallback model is asked.
 */
class GeminiFallbackHttpStubTest {

    private static final String API_KEY = "test-key-not-real";
    private static final String PRIMARY = "gemini-stub-primary";
    private static final String FALLBACK = "gemini-stub-fallback";
    private static final String ANSWER =
            "{\"title\":\"Klotter på vägg\",\"description\":\"Klotter på en husvägg.\","
                    + "\"category\":\"Klotter och skadegörelse\",\"isIssue\":true}";

    private final List<String> paths = new CopyOnWriteArrayList<>();
    private volatile int primaryStatus = 429;
    private volatile int primaryFailures = Integer.MAX_VALUE;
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
        if (analyzer != null) {
            analyzer.close();
        }
        if (chatModel instanceof AutoCloseable closeable) {
            closeable.close();
        }
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        paths.add(path);
        exchange.getRequestBody().readAllBytes();
        boolean primaryCall = path.contains(PRIMARY);
        long primaryCalls = paths.stream().filter(p -> p.contains(PRIMARY)).count();
        int status = primaryCall && primaryCalls <= primaryFailures ? primaryStatus : 200;
        String body =
                status == 200
                        ? "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":"
                                + quote(ANSWER)
                                + "}]},\"finishReason\":\"STOP\",\"index\":0}]}"
                        : "{\"error\":{\"code\":"
                                + status
                                + ",\"message\":\"try later\",\"status\":\""
                                + (status == 429 ? "RESOURCE_EXHAUSTED" : "UNAVAILABLE")
                                + "\"}}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private Optional<CaseSuggestion> analyze() {
        AiProperties properties =
                new AiProperties(
                        API_KEY, PRIMARY, Duration.ofSeconds(10), FALLBACK, Duration.ofMillis(10));
        String baseUrl = "http://localhost:" + server.getAddress().getPort() + "/";
        chatModel = GeminiClients.chatModel(properties, baseUrl);
        analyzer =
                new GeminiImageAnalyzer(
                        chatModel,
                        new MetadataStripper(),
                        PRIMARY,
                        properties.timeout(),
                        GeminiRetry.of(properties));
        return analyzer.analyze(
                MetadataStripperTest.fixture("jpeg-without-exif.jpg"), "image/jpeg");
    }

    @Test
    void aQuotaErrorIsRetriedTwiceAndThenTheFallbackModelAnswers() {
        Optional<CaseSuggestion> suggestion = analyze();

        assertThat(suggestion).map(CaseSuggestion::category).contains(Category.GRAFFITI);
        assertThat(paths).hasSize(4);
        assertThat(paths.subList(0, 3)).allMatch(p -> p.endsWith(PRIMARY + ":generateContent"));
        assertThat(paths.get(3)).endsWith(FALLBACK + ":generateContent");
    }

    @Test
    void anOverloadedModelThatRecoversIsUsedWithoutTheFallback() {
        primaryStatus = 503;
        primaryFailures = 1;

        Optional<CaseSuggestion> suggestion = analyze();

        assertThat(suggestion).isPresent();
        assertThat(paths).hasSize(2).allMatch(p -> p.endsWith(PRIMARY + ":generateContent"));
    }
}
