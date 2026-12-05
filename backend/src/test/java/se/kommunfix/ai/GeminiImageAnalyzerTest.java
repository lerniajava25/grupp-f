package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.GpsDirectory;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;

/** Gemini is never called here: the ChatModel is a Mockito mock. */
class GeminiImageAnalyzerTest {

    private static final String ANSWER =
            "{\"title\":\"Trasig gatlykta\",\"description\":\"Lyktan lyser inte. Bil ABC 123"
                    + " står under.\",\"category\":\"Gatubelysning\",\"isIssue\":true}";

    private final ChatModel chatModel = mock(ChatModel.class);
    private GeminiImageAnalyzer analyzer =
            new GeminiImageAnalyzer(
                    chatModel, new MetadataStripper(), "gemini-test-model", Duration.ofSeconds(5));

    @AfterEach
    void close() {
        analyzer.close();
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private Prompt sentPrompt() {
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        return prompt.getValue();
    }

    @Test
    void sendsThePromptAndTheImageAndParsesTheAnswer() {
        when(chatModel.call(any(Prompt.class))).thenReturn(answer(ANSWER));
        byte[] image = MetadataStripperTest.fixture("jpeg-without-exif.jpg");

        Optional<CaseSuggestion> suggestion = analyzer.analyze(image, "image/jpeg");

        assertThat(suggestion)
                .contains(
                        new CaseSuggestion(
                                "Trasig gatlykta",
                                "Lyktan lyser inte. Bil [registreringsnummer] står under.",
                                Category.STREET_LIGHTING,
                                true));
        Prompt prompt = sentPrompt();
        UserMessage message = prompt.getUserMessage();
        assertThat(message.getText()).isEqualTo(CaseSuggestionPrompt.text());
        assertThat(message.getMedia()).hasSize(1);
        Media media = message.getMedia().getFirst();
        assertThat(media.getMimeType().toString()).isEqualTo("image/jpeg");
        assertThat(media.getDataAsByteArray()).isEqualTo(image);
    }

    @Test
    void asksTheConfiguredModelForJson() {
        when(chatModel.call(any(Prompt.class))).thenReturn(answer(ANSWER));

        analyzer.analyze(MetadataStripperTest.fixture("png-without-exif.png"), "image/png");

        assertThat(sentPrompt().getOptions()).isInstanceOf(GoogleGenAiChatOptions.class);
        GoogleGenAiChatOptions options = (GoogleGenAiChatOptions) sentPrompt().getOptions();
        assertThat(options.getModel()).isEqualTo("gemini-test-model");
        assertThat(options.getResponseMimeType()).isEqualTo("application/json");
    }

    @Test
    void neverSendsGpsOrOtherMetadata() throws Exception {
        when(chatModel.call(any(Prompt.class))).thenReturn(answer(ANSWER));
        byte[] original = MetadataStripperTest.fixture("jpeg-with-gps.jpg");

        analyzer.analyze(original, "image/jpeg");

        byte[] sent = sentPrompt().getUserMessage().getMedia().getFirst().getDataAsByteArray();
        assertThat(sent).isNotEqualTo(original);
        assertThat(
                        ImageMetadataReader.readMetadata(new ByteArrayInputStream(sent))
                                .getFirstDirectoryOfType(GpsDirectory.class))
                .isNull();
    }

    @Test
    void sendsNothingForFormatsThatCannotBeStripped() {
        Optional<CaseSuggestion> suggestion =
                analyzer.analyze(MetadataStripperTest.fixture("heic-with-gps.heic"), "image/heic");

        assertThat(suggestion).isEmpty();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void providerErrorsSuchAsQuotaGiveNoSuggestion() {
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new IllegalStateException("429 RESOURCE_EXHAUSTED: quota exceeded"));

        assertThat(
                        analyzer.analyze(
                                MetadataStripperTest.fixture("jpeg-without-exif.jpg"),
                                "image/jpeg"))
                .isEmpty();
    }

    @Test
    void aSlowProviderTimesOutWithNoSuggestion() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        when(chatModel.call(any(Prompt.class)))
                .thenAnswer(invocation -> {
                    release.await(10, TimeUnit.SECONDS);
                    return answer(ANSWER);
                });
        analyzer.close();
        analyzer =
                new GeminiImageAnalyzer(
                        chatModel, new MetadataStripper(), "m", Duration.ofMillis(200));

        long start = System.nanoTime();
        Optional<CaseSuggestion> suggestion =
                analyzer.analyze(
                        MetadataStripperTest.fixture("jpeg-without-exif.jpg"), "image/jpeg");
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        release.countDown();

        assertThat(suggestion).isEmpty();
        assertThat(took).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void unusableAnswersGiveNoSuggestion() {
        byte[] image = MetadataStripperTest.fixture("jpeg-without-exif.jpg");

        when(chatModel.call(any(Prompt.class))).thenReturn(answer("Det här är ingen JSON"));
        assertThat(analyzer.analyze(image, "image/jpeg")).isEmpty();

        when(chatModel.call(any(Prompt.class))).thenReturn(answer(null));
        assertThat(analyzer.analyze(image, "image/jpeg")).isEmpty();

        when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of()));
        assertThat(analyzer.analyze(image, "image/jpeg")).isEmpty();

        when(chatModel.call(any(Prompt.class))).thenReturn(null);
        assertThat(analyzer.analyze(image, "image/jpeg")).isEmpty();
    }

    @Test
    void anInterruptedCallerGetsNoSuggestionAndKeepsTheInterruptFlag() {
        when(chatModel.call(any(Prompt.class))).thenReturn(answer(ANSWER));
        Thread.currentThread().interrupt();
        try {
            assertThat(
                            analyzer.analyze(
                                    MetadataStripperTest.fixture("jpeg-without-exif.jpg"),
                                    "image/jpeg"))
                    .isEmpty();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }
}
