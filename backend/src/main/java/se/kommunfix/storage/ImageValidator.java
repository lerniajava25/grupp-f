package se.kommunfix.storage;

/** Validates uploaded images by size and file signature (magic bytes), not just declared type. */
public class ImageValidator {

    /** Largest accepted image: 10 MB. */
    public static final long MAX_SIZE_BYTES = 10L * 1024 * 1024;

    private static final String ACCEPTED = "Only JPEG, PNG and WebP images are accepted.";

    /** Shown to the user (Swedish), as the iPhone's default format is the most likely mistake. */
    public static final String HEIC_NOT_SUPPORTED =
            "HEIC stöds inte. Spara bilden som JPEG (mobilens webbläsare gör det oftast"
                    + " automatiskt).";

    /**
     * Returns the detected image type, or throws {@link InvalidImageException}. Messages never echo
     * the client's input.
     */
    public ImageType validate(byte[] bytes, String declaredContentType) {
        if (bytes == null || bytes.length == 0) {
            throw new InvalidImageException(
                    InvalidImageException.Reason.EMPTY, "The file is empty.");
        }
        if (bytes.length > MAX_SIZE_BYTES) {
            throw new InvalidImageException(
                    InvalidImageException.Reason.TOO_LARGE,
                    "The image is " + bytes.length + " bytes; the maximum is 10 MB.");
        }
        if (ImageType.isHeicContentType(declaredContentType) || ImageType.isHeic(bytes)) {
            throw new InvalidImageException(
                    InvalidImageException.Reason.UNSUPPORTED_TYPE, HEIC_NOT_SUPPORTED);
        }
        ImageType declared =
                ImageType.fromContentType(declaredContentType)
                        .orElseThrow(() ->
                                new InvalidImageException(
                                        InvalidImageException.Reason.UNSUPPORTED_TYPE,
                                        ACCEPTED
                                                + " The declared content type is not one of them."));
        ImageType detected =
                ImageType.detect(bytes)
                        .orElseThrow(() ->
                                new InvalidImageException(
                                        InvalidImageException.Reason.UNSUPPORTED_TYPE,
                                        ACCEPTED + " The file content is not one of them."));
        if (detected != declared) {
            throw new InvalidImageException(
                    InvalidImageException.Reason.CONTENT_MISMATCH,
                    "The file content is "
                            + detected.contentType()
                            + " but was declared as "
                            + declared.contentType()
                            + ".");
        }
        return detected;
    }
}
