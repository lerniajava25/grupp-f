package se.kommunfix.imaging;

/** heif-convert is not installed, could not be run or took too long. The image may be fine. */
public class HeicConverterUnavailableException extends Exception {

    private static final long serialVersionUID = 1L;

    public HeicConverterUnavailableException(String message) {
        super(message);
    }
}
