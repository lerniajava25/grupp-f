package se.kommunfix.image;

/**
 * The position to start from on the map; the user confirms or moves it. The numbers are null when
 * the source is NONE.
 *
 * @param source EXIF: GPS in the image. DEVICE: the position sent with the upload, used because the
 *     photo is new. NONE: no usable position, so the user places the pin on the map.
 * @param accuracyMeters accuracy sent by the device; only for DEVICE
 */
public record ImageLocation(
        LocationSource source, Double latitude, Double longitude, Double accuracyMeters) {

    static final ImageLocation NONE = new ImageLocation(LocationSource.NONE, null, null, null);

    /** Never prints the position: it is personal data (GDPR). */
    @Override
    public String toString() {
        return "ImageLocation[source=" + source + "]";
    }
}
