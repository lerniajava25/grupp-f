package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.GpsDirectory;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CaseSuggestionServiceTest {

    /** Records what it receives. */
    static final class RecordingAnalyzer implements ImageAnalyzer {
        final List<byte[]> images = new ArrayList<>();
        final List<String> contentTypes = new ArrayList<>();
        private final Optional<CaseSuggestion> answer;

        RecordingAnalyzer(Optional<CaseSuggestion> answer) {
            this.answer = answer;
        }

        @Override
        public Optional<CaseSuggestion> analyze(byte[] image, String contentType) {
            images.add(image);
            contentTypes.add(contentType);
            return answer;
        }
    }

    private static final CaseSuggestion SUGGESTION =
            new CaseSuggestion(
                    "Trasig lykta", "Lyktan lyser inte.", Category.STREET_LIGHTING, true);

    @Test
    void sendsTheImageWithoutMetadataAndReturnsTheSuggestion() throws Exception {
        RecordingAnalyzer analyzer = new RecordingAnalyzer(Optional.of(SUGGESTION));
        CaseSuggestionService service = new CaseSuggestionService(analyzer, new MetadataStripper());

        assertThat(service.suggest(MetadataStripperTest.fixture("jpeg-with-gps.jpg"), "image/jpeg"))
                .contains(SUGGESTION);

        assertThat(analyzer.images).hasSize(1);
        assertThat(analyzer.contentTypes).containsExactly("image/jpeg");
        assertThat(
                        ImageMetadataReader.readMetadata(
                                        new ByteArrayInputStream(analyzer.images.get(0)))
                                .getFirstDirectoryOfType(GpsDirectory.class))
                .as("no GPS reaches the analyzer")
                .isNull();
    }

    @Test
    void heicIsConvertedAndSentAsJpegWithoutMetadata() throws Exception {
        RecordingAnalyzer analyzer = new RecordingAnalyzer(Optional.of(SUGGESTION));
        CaseSuggestionService service = new CaseSuggestionService(analyzer, new MetadataStripper());

        assertThat(
                        service.suggest(
                                MetadataStripperTest.fixture("heic-with-gps.heic"), "image/heic"))
                .contains(SUGGESTION);

        assertThat(analyzer.contentTypes).containsExactly("image/jpeg");
        byte[] sent = analyzer.images.get(0);
        assertThat(sent[0] & 0xFF).isEqualTo(0xFF);
        assertThat(sent[1] & 0xFF).isEqualTo(0xD8);
        assertThat(
                        ImageMetadataReader.readMetadata(new ByteArrayInputStream(sent))
                                .getFirstDirectoryOfType(GpsDirectory.class))
                .as("no GPS reaches the analyzer")
                .isNull();
    }

    @Test
    void analyzerFailuresAndEmptyAnswersGiveNoSuggestion() {
        ImageAnalyzer failing =
                (image, type) -> {
                    throw new IllegalStateException("provider down");
                };
        assertThat(
                        new CaseSuggestionService(failing, new MetadataStripper())
                                .suggest(
                                        MetadataStripperTest.fixture("jpeg-with-gps.jpg"),
                                        "image/jpeg"))
                .isEmpty();
        ImageAnalyzer nothing = (image, type) -> Optional.empty();
        assertThat(
                        new CaseSuggestionService(nothing, new MetadataStripper())
                                .suggest(
                                        MetadataStripperTest.fixture("jpeg-with-gps.jpg"),
                                        "image/jpeg"))
                .isEmpty();
        ImageAnalyzer nullAnswer = (image, type) -> null;
        assertThat(
                        new CaseSuggestionService(nullAnswer, new MetadataStripper())
                                .suggest(
                                        MetadataStripperTest.fixture("jpeg-with-gps.jpg"),
                                        "image/jpeg"))
                .isEmpty();
    }
}
