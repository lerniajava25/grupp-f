package se.kommunfix.imaging;

/**
 * An upright JPEG without any metadata, made by {@link JpegNormalizer}.
 *
 * @param jpeg the JPEG bytes
 * @param width width of the JPEG in pixels
 * @param height height of the JPEG in pixels
 * @param sourceWidth width of the decoded input (before orientation and scaling), for logging
 * @param sourceHeight height of the decoded input, for logging
 */
public record NormalizedImage(
        byte[] jpeg, int width, int height, int sourceWidth, int sourceHeight) {

    public static final String CONTENT_TYPE = "image/jpeg";
}
