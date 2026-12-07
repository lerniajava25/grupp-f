package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** CaseSuggestionService sends the AI copy (AiImageConverter), never the original. */
@ExtendWith(OutputCaptureExtension.class)
class CaseSuggestionPipelineTest {

    private static final CaseSuggestion SUGGESTION =
            new CaseSuggestion("Klotter", "Klotter på vägg.", Category.GRAFFITI, true);

    private final List<byte[]> received = new ArrayList<>();
    private final List<String> types = new ArrayList<>();
    private final ImageAnalyzer analyzer =
            (image, type) -> {
                received.add(image);
                types.add(type);
                return Optional.of(SUGGESTION);
            };
    private final CaseSuggestionService service =
            new CaseSuggestionService(analyzer, new MetadataStripper());

    @Test
    void webpGetsASuggestionThroughItsJpegCopy() {
        assertThat(
                        service.suggest(
                                AiImageConverterTest.fixture("/ai-image/webp-with-gps.webp"),
                                "image/webp"))
                .contains(SUGGESTION);
        assertThat(types).containsExactly("image/jpeg");
    }

    @Test
    void theAnalyzerGetsTheDownscaledCopyAndItsSizeIsLogged(CapturedOutput output)
            throws Exception {
        service.suggest(
                AiImageConverterTest.fixture("/ai-image/jpeg-large-4000x3000.jpg"), "image/jpeg");

        BufferedImage sent = ImageIO.read(new ByteArrayInputStream(received.getFirst()));
        assertThat(sent.getWidth()).isEqualTo(1600);
        assertThat(sent.getHeight()).isEqualTo(1200);
        assertThat(output)
                .contains(
                        "AI copy: image/jpeg 4000x3000 -> JPEG 1600x1200, "
                                + received.getFirst().length
                                + " bytes");
    }

    @Test
    void anImageThatCannotBeDecodedIsLoggedAndNeverSent(CapturedOutput output) {
        byte[] heic = AiImageConverterTest.fixture("/ai-image/heic-rotated.heic");
        byte[] broken = java.util.Arrays.copyOf(heic, heic.length / 3);

        assertThat(service.suggest(broken, "image/heic")).isEmpty();

        assertThat(received).isEmpty();
        assertThat(output)
                .contains("No AI copy for image/heic")
                .contains("could not be decoded")
                .contains("suggestion will be null");
    }
}
