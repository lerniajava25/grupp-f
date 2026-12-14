package se.kommunfix.metadata;

import static org.assertj.core.api.Assertions.assertThat;

import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import java.io.InputStream;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** The moment the photo was taken (DateTimeOriginal), used to decide if a position is current. */
class OriginalCaptureTimeTest {

    private static Metadata exif(String original, String offset) {
        ExifSubIFDDirectory exif = new ExifSubIFDDirectory();
        if (original != null) {
            exif.setString(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL, original);
        }
        if (offset != null) {
            exif.setString(ExifSubIFDDirectory.TAG_TIME_ZONE_ORIGINAL, offset);
        }
        Metadata metadata = new Metadata();
        metadata.addDirectory(exif);
        return metadata;
    }

    @Test
    void usesTheOffsetWhenPresent() {
        assertThat(MetadataService.originalTakenAt(exif("2026:07:01 12:00:00", "-05:00")))
                .contains(Instant.parse("2026-07-01T17:00:00Z"));
    }

    @Test
    void withoutAnOffsetItIsSwedishTime() {
        assertThat(MetadataService.originalTakenAt(exif("2026:07:01 12:00:00", null)))
                .contains(Instant.parse("2026-07-01T10:00:00Z"));
        assertThat(MetadataService.originalTakenAt(exif("2026:12:01 12:00:00", null)))
                .contains(Instant.parse("2026-12-01T11:00:00Z"));
    }

    @Test
    void anInvalidOffsetCountsAsMissing() {
        assertThat(MetadataService.originalTakenAt(exif("2026:07:01 12:00:00", "   :  ")))
                .contains(Instant.parse("2026-07-01T10:00:00Z"));
    }

    @Test
    void onlyDateTimeOriginalCounts() {
        Metadata metadata = exif(null, "+01:00");
        metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class)
                .setString(ExifSubIFDDirectory.TAG_DATETIME_DIGITIZED, "2026:07:01 12:00:00");
        assertThat(MetadataService.originalTakenAt(metadata)).isEmpty();
        assertThat(MetadataService.originalTakenAt(new Metadata())).isEmpty();
    }

    @Test
    void readsItFromARealHeic() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/heic/iphone-like.heic")) {
            ImageMetadata metadata = new MetadataService().extract(in.readAllBytes());
            assertThat(metadata.originalTakenAt()).contains(Instant.parse("2026-11-20T13:30:15Z"));
            assertThat(metadata.toString()).doesNotContain("2026");
        }
    }
}
