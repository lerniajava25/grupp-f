package se.kommunfix.metadata;

import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.GeoLocation;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import java.io.ByteArrayInputStream;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Reads EXIF/GPS metadata from uploaded images (JPEG, PNG, WebP and HEIC) with metadata-extractor.
 *
 * <p>Missing or broken metadata never throws: the affected values are simply empty. Nothing is
 * logged, because GPS position and capture time are personal data (GDPR).
 */
@Service
public class MetadataService {

    /** EXIF date format "yyyy:MM:dd HH:mm:ss", strict (no 0000:00:00 or Feb 30). */
    private static final DateTimeFormatter EXIF_DATE =
            DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss")
                    .withResolverStyle(ResolverStyle.STRICT);

    /** For photos without OffsetTimeOriginal: the app is used in Sweden. */
    private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");

    /** Below this, both coordinates count as 0,0 ("null island"): a typical bogus GPS value. */
    private static final double NULL_ISLAND_TOLERANCE = 1e-7;

    public ImageMetadata extract(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return ImageMetadata.empty();
        }
        Metadata metadata;
        try {
            metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
        } catch (Exception e) { // ImageProcessingException, IOException and any parser bug
            return ImageMetadata.empty();
        }
        Optional<GeoLocation> position = safely(() -> position(metadata));
        return new ImageMetadata(
                position.map(GeoLocation::getLatitude),
                position.map(GeoLocation::getLongitude),
                safely(() -> capturedAt(metadata)),
                safely(() -> orientation(metadata)),
                safely(() -> originalTakenAt(metadata)));
    }

    /** Both coordinates in range, and not 0,0. */
    static boolean validCoordinates(double latitude, double longitude) {
        return Double.isFinite(latitude)
                && Double.isFinite(longitude)
                && Math.abs(latitude) <= 90
                && Math.abs(longitude) <= 180
                && !(Math.abs(latitude) < NULL_ISLAND_TOLERANCE
                        && Math.abs(longitude) < NULL_ISLAND_TOLERANCE);
    }

    /** EXIF orientations are 1–8. */
    static boolean validOrientation(int orientation) {
        return orientation >= 1 && orientation <= 8;
    }

    private static Optional<GeoLocation> position(Metadata metadata) {
        GpsDirectory gps = metadata.getFirstDirectoryOfType(GpsDirectory.class);
        GeoLocation location = gps == null ? null : gps.getGeoLocation();
        if (location == null
                || !validCoordinates(location.getLatitude(), location.getLongitude())) {
            return Optional.empty();
        }
        return Optional.of(location);
    }

    private static Optional<LocalDateTime> capturedAt(Metadata metadata) {
        ExifSubIFDDirectory exif = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        if (exif == null) {
            return Optional.empty();
        }
        Optional<LocalDateTime> original =
                parse(exif.getString(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL));
        return original.isPresent()
                ? original
                : parse(exif.getString(ExifSubIFDDirectory.TAG_DATETIME_DIGITIZED));
    }

    static Optional<Instant> originalTakenAt(Metadata metadata) {
        ExifSubIFDDirectory exif = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        if (exif == null) {
            return Optional.empty();
        }
        ZoneId zone = zone(exif.getString(ExifSubIFDDirectory.TAG_TIME_ZONE_ORIGINAL));
        return parse(exif.getString(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL))
                .map(taken -> taken.atZone(zone).toInstant());
    }

    private static ZoneId zone(String offset) {
        try {
            return offset == null ? SWEDEN : ZoneOffset.of(offset.trim());
        } catch (DateTimeException e) {
            return SWEDEN;
        }
    }

    private static Optional<LocalDateTime> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDateTime.parse(value.trim(), EXIF_DATE));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static Optional<Integer> orientation(Metadata metadata) {
        ExifIFD0Directory ifd0 = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
        Integer value = ifd0 == null ? null : ifd0.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
        return value != null && validOrientation(value) ? Optional.of(value) : Optional.empty();
    }

    /** One broken value never hides the others, and never throws. */
    private static <T> Optional<T> safely(Supplier<Optional<T>> read) {
        try {
            return read.get();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
