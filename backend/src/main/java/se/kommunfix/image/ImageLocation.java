package se.kommunfix.image;

import io.swagger.v3.oas.annotations.media.Schema;

/** The position to start from on the map. The numbers are null when the source is NONE. */
@Schema(description = "Suggested position; the user confirms or moves it on the map")
public record ImageLocation(
        @Schema(
                        description =
                                "EXIF: GPS in the image. DEVICE: the position sent with the"
                                        + " upload, used because the photo is new. NONE: no usable"
                                        + " position, so the user places the pin on the map.",
                        requiredMode = Schema.RequiredMode.REQUIRED)
                LocationSource source,
        @Schema(description = "WGS84 latitude", nullable = true, example = "57.7066")
                Double latitude,
        @Schema(description = "WGS84 longitude", nullable = true, example = "11.9668")
                Double longitude,
        @Schema(
                        description = "Accuracy sent by the device; only for DEVICE",
                        nullable = true,
                        example = "12.5")
                Double accuracyMeters) {

    static final ImageLocation NONE = new ImageLocation(LocationSource.NONE, null, null, null);

    /** Never prints the position: it is personal data (GDPR). */
    @Override
    public String toString() {
        return "ImageLocation[source=" + source + "]";
    }
}
