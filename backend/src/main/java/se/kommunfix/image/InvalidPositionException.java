package se.kommunfix.image;

/** The position sent with an upload is incomplete or out of range. The message never echoes it. */
class InvalidPositionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    InvalidPositionException(String message) {
        super(message);
    }
}
