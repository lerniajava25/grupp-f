package se.kommunfix.image;

/** The image is HEIC and the converter is missing or too slow. Another try may work. */
class HeicNotConvertedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    HeicNotConvertedException() {
        super("The HEIC image could not be converted. Try again later, or send it as JPEG.");
    }
}
