package se.kommunfix.imaging;

/**
 * The image could not be turned into a JPEG: unsupported format, no decoder, or broken content. The
 * message never contains image data.
 */
public class UnreadableImageException extends Exception {

    private static final long serialVersionUID = 1L;

    public UnreadableImageException(String message) {
        super(message);
    }
}
