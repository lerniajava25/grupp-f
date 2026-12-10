package se.kommunfix.storage;

/** Thrown when an uploaded file is not an accepted image. */
public class InvalidImageException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the file was rejected. */
    public enum Reason {
        EMPTY,
        TOO_LARGE,
        UNSUPPORTED_TYPE,
        CONTENT_MISMATCH,
        /** Right signature, but the image cannot be decoded (e.g. a truncated file). */
        UNREADABLE
    }

    private final Reason reason;

    public InvalidImageException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
