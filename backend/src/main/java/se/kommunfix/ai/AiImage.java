package se.kommunfix.ai;

/**
 * The copy of an uploaded image that is sent to the AI: an upright JPEG of at most {@link
 * AiImageConverter#MAX_SIDE} px without any metadata. It is made from the stored JPEG.
 */
public record AiImage(byte[] jpeg, int width, int height) {

    public static final String CONTENT_TYPE = "image/jpeg";
}
