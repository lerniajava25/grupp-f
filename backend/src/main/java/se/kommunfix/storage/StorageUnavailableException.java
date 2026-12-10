package se.kommunfix.storage;

/**
 * Garage could not be reached or answered with an error. The message never contains its details.
 */
public class StorageUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public StorageUnavailableException(Throwable cause) {
        super("The image storage did not answer", cause);
    }
}
