package se.kommunfix.metadata;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Metadata read from an image. Any value may be missing.
 *
 * @param latitude WGS84 decimal degrees, negative south; only present together with longitude
 * @param longitude WGS84 decimal degrees, negative west; only present together with latitude
 * @param capturedAt EXIF DateTimeOriginal: the camera's local time (EXIF stores no time zone)
 * @param orientation EXIF orientation 1–8
 * @param originalTakenAt the moment of DateTimeOriginal (never another date field), with
 *     OffsetTimeOriginal, or as Swedish time if the image has no offset
 */
public record ImageMetadata(
        Optional<Double> latitude,
        Optional<Double> longitude,
        Optional<LocalDateTime> capturedAt,
        Optional<Integer> orientation,
        Optional<Instant> originalTakenAt) {

    private static final ImageMetadata EMPTY =
            new ImageMetadata(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());

    public ImageMetadata {
        latitude = latitude == null ? Optional.empty() : latitude;
        longitude = longitude == null ? Optional.empty() : longitude;
        capturedAt = capturedAt == null ? Optional.empty() : capturedAt;
        orientation = orientation == null ? Optional.empty() : orientation;
        originalTakenAt = originalTakenAt == null ? Optional.empty() : originalTakenAt;
    }

    /** No metadata at all. */
    public static ImageMetadata empty() {
        return EMPTY;
    }

    /**
     * Never prints the values: GPS position and capture time are personal data (GDPR), so they must
     * not end up in logs or error messages by accident.
     */
    @Override
    public String toString() {
        return "ImageMetadata[latitude="
                + presence(latitude)
                + ", longitude="
                + presence(longitude)
                + ", capturedAt="
                + presence(capturedAt)
                + ", orientation="
                + presence(orientation)
                + ", originalTakenAt="
                + presence(originalTakenAt)
                + "]";
    }

    private static String presence(Optional<?> value) {
        return value.isPresent() ? "present" : "absent";
    }
}
