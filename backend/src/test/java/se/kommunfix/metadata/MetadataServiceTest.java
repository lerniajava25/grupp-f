package se.kommunfix.metadata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Fixtures: src/test/resources/metadata (synthetic, documented in its README.md). */
class MetadataServiceTest {

    private static final double EPSILON = 1e-6;
    private final MetadataService service = new MetadataService();

    static byte[] fixture(String name) {
        try (InputStream in = MetadataServiceTest.class.getResourceAsStream("/metadata/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture " + name);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void assertEmpty(ImageMetadata metadata) {
        assertThat(metadata).isEqualTo(ImageMetadata.empty());
        assertThat(metadata.latitude()).isEmpty();
        assertThat(metadata.longitude()).isEmpty();
        assertThat(metadata.capturedAt()).isEmpty();
        assertThat(metadata.orientation()).isEmpty();
    }

    @Test
    void readsGpsCaptureTimeAndOrientationFromAJpeg() {
        ImageMetadata metadata = service.extract(fixture("jpeg-with-gps.jpg"));

        assertThat(metadata.latitude())
                .hasValueSatisfying(v -> assertThat(v).isCloseTo(57.7066, within(EPSILON)));
        assertThat(metadata.longitude())
                .hasValueSatisfying(v -> assertThat(v).isCloseTo(11.9668, within(EPSILON)));
        assertThat(metadata.capturedAt()).contains(LocalDateTime.of(2026, 11, 20, 14, 30, 15));
        assertThat(metadata.orientation()).contains(6);
    }

    @Test
    void readsTheSameValuesFromAHeic() {
        ImageMetadata metadata = service.extract(fixture("heic-with-gps.heic"));

        assertThat(metadata.latitude())
                .hasValueSatisfying(v -> assertThat(v).isCloseTo(57.7066, within(EPSILON)));
        assertThat(metadata.longitude())
                .hasValueSatisfying(v -> assertThat(v).isCloseTo(11.9668, within(EPSILON)));
        assertThat(metadata.capturedAt()).contains(LocalDateTime.of(2026, 11, 20, 14, 30, 15));
        assertThat(metadata.orientation()).contains(6);
    }

    @Test
    void southernLatitudesAreNegative() {
        ImageMetadata metadata = service.extract(fixture("jpeg-gps-southern.jpg"));

        assertThat(metadata.latitude())
                .hasValueSatisfying(v -> assertThat(v).isCloseTo(-33.8568, within(EPSILON)));
        assertThat(metadata.longitude())
                .hasValueSatisfying(v -> assertThat(v).isCloseTo(151.2153, within(EPSILON)));
    }

    @Test
    void nullIslandIsIgnoredButTheRestIsKept() {
        ImageMetadata metadata = service.extract(fixture("jpeg-gps-null-island.jpg"));

        assertThat(metadata.latitude()).isEmpty();
        assertThat(metadata.longitude()).isEmpty();
        assertThat(metadata.capturedAt()).contains(LocalDateTime.of(2026, 1, 2, 3, 4, 5));
    }

    @Test
    void impossibleCoordinatesAreIgnored() {
        ImageMetadata metadata = service.extract(fixture("jpeg-gps-invalid-latitude.jpg"));

        assertThat(metadata.latitude()).isEmpty();
        assertThat(metadata.longitude()).as("never half a position").isEmpty();
    }

    @Test
    void invalidOrientationIsIgnored() {
        ImageMetadata metadata = service.extract(fixture("jpeg-invalid-orientation.jpg"));

        assertThat(metadata.orientation()).isEmpty();
        assertThat(metadata.capturedAt()).contains(LocalDateTime.of(2026, 11, 20, 14, 30, 15));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"jpeg-without-exif.jpg", "png-without-exif.png", "jpeg-broken-exif.jpg"})
    void imagesWithoutUsableMetadataGiveEmptyValues(String name) {
        assertEmpty(service.extract(fixture(name)));
    }

    @Test
    void brokenInputNeverThrows() {
        // Deterministic "noise": arbitrary bytes that are no known image format.
        byte[] random = new byte[512];
        for (int i = 0; i < random.length; i++) {
            random[i] = (byte) (i * 131 + 17);
        }
        byte[] gps = fixture("jpeg-with-gps.jpg");

        assertEmpty(service.extract(null));
        assertEmpty(service.extract(new byte[0]));
        assertEmpty(service.extract(random));
        assertEmpty(
                service.extract(
                        "<html>not an image</html>"
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        // Cut off inside the EXIF segment.
        assertThat(service.extract(Arrays.copyOf(gps, 60))).isNotNull();
        for (int length = 1; length < gps.length; length += 7) {
            assertThat(service.extract(Arrays.copyOf(gps, length))).isNotNull();
        }
    }

    @Test
    void coordinateRanges() {
        assertThat(MetadataService.validCoordinates(90, 180)).isTrue();
        assertThat(MetadataService.validCoordinates(-90, -180)).isTrue();
        assertThat(MetadataService.validCoordinates(0, 10.5)).isTrue();
        assertThat(MetadataService.validCoordinates(57.7, 0)).isTrue();
        assertThat(MetadataService.validCoordinates(0, 0)).as("null island").isFalse();
        assertThat(MetadataService.validCoordinates(90.0001, 0)).isFalse();
        assertThat(MetadataService.validCoordinates(0, -180.0001)).isFalse();
        assertThat(MetadataService.validCoordinates(Double.NaN, 1)).isFalse();
        assertThat(MetadataService.validCoordinates(1, Double.POSITIVE_INFINITY)).isFalse();
    }

    @Test
    void orientationRange() {
        for (int valid = 1; valid <= 8; valid++) {
            assertThat(MetadataService.validOrientation(valid)).isTrue();
        }
        assertThat(MetadataService.validOrientation(0)).isFalse();
        assertThat(MetadataService.validOrientation(9)).isFalse();
    }

    @Test
    void toStringNeverContainsTheValues() {
        String text = service.extract(fixture("jpeg-with-gps.jpg")).toString();

        assertThat(text).doesNotContain("57.7").doesNotContain("11.96").doesNotContain("2026");
        assertThat(text).contains("present");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void nothingIsLoggedOrPrintedWhileExtracting(CapturedOutput output) {
        service.extract(fixture("jpeg-with-gps.jpg"));
        service.extract(fixture("jpeg-broken-exif.jpg"));
        service.extract(new byte[] {1, 2, 3});

        assertThat(output.getAll())
                .doesNotContain("57.7")
                .doesNotContain("11.96")
                .doesNotContain("2026");
    }
}
