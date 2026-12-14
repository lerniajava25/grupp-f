package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import se.kommunfix.metadata.ImageMetadata;

/** Which position the user starts from: the image's, the device's or none. */
class LocationResolverTest {

    private static final Instant UPLOAD = Instant.parse("2026-12-14T12:00:00Z");
    private static final DevicePosition DEVICE = new DevicePosition(59.3293, 18.0686, 12.5);
    private static final ImageLocation FROM_DEVICE =
            new ImageLocation(LocationSource.DEVICE, 59.3293, 18.0686, 12.5);

    private final LocationResolver resolver = new LocationResolver(Duration.ofMinutes(15));

    private static ImageMetadata photo(boolean gps, Instant takenAt) {
        return new ImageMetadata(
                gps ? Optional.of(57.7066) : Optional.empty(),
                gps ? Optional.of(11.9668) : Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.ofNullable(takenAt));
    }

    @Test
    void exifGpsAlwaysWins() {
        ImageLocation exif = new ImageLocation(LocationSource.EXIF, 57.7066, 11.9668, null);
        assertThat(resolver.resolve(photo(true, UPLOAD), Optional.of(DEVICE), UPLOAD))
                .isEqualTo(exif);
        assertThat(resolver.resolve(photo(true, null), Optional.empty(), UPLOAD)).isEqualTo(exif);
    }

    @Test
    void aNewPhotoWithoutGpsUsesTheDevicePosition() {
        for (Duration age : new Duration[] {Duration.ZERO, Duration.ofMinutes(15)}) {
            assertThat(
                            resolver.resolve(
                                    photo(false, UPLOAD.minus(age)), Optional.of(DEVICE), UPLOAD))
                    .as("taken %s before the upload", age)
                    .isEqualTo(FROM_DEVICE);
        }
    }

    @Test
    void anOldPhotoHasNoPosition() {
        Instant takenAt = UPLOAD.minus(Duration.ofMinutes(15)).minusSeconds(1);
        assertThat(resolver.resolve(photo(false, takenAt), Optional.of(DEVICE), UPLOAD))
                .isEqualTo(ImageLocation.NONE);
    }

    @Test
    void aPhotoWithoutCaptureTimeHasNoPosition() {
        assertThat(resolver.resolve(photo(false, null), Optional.of(DEVICE), UPLOAD))
                .isEqualTo(ImageLocation.NONE);
    }

    @Test
    void aCaptureTimeInTheFutureIsNotTrusted() {
        assertThat(
                        resolver.resolve(
                                photo(false, UPLOAD.plusSeconds(1)), Optional.of(DEVICE), UPLOAD))
                .isEqualTo(ImageLocation.NONE);
    }

    @Test
    void withoutADevicePositionThereIsNone() {
        assertThat(resolver.resolve(photo(false, UPLOAD), Optional.empty(), UPLOAD))
                .isEqualTo(ImageLocation.NONE);
    }

    @Test
    void theAgeLimitIsASetting() {
        LocationResolver oneHour = new LocationResolver(Duration.ofHours(1));
        assertThat(
                        oneHour.resolve(
                                photo(false, UPLOAD.minus(Duration.ofMinutes(59))),
                                Optional.of(DEVICE),
                                UPLOAD))
                .isEqualTo(FROM_DEVICE);
    }
}
