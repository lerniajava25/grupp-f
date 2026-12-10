package se.kommunfix.image;

/** The key is not a canonical UUID. Never sent to storage, and never echoed. */
class InvalidImageKeyException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    InvalidImageKeyException() {
        super("The image key must be a UUID, as returned by POST /api/images/analyze.");
    }
}
