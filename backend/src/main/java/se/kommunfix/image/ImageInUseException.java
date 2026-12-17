package se.kommunfix.image;

/** "Kör AI igen" on an image that already belongs to a case: refused with 409, never deleted. */
public class ImageInUseException extends RuntimeException {

    public ImageInUseException() {
        super("The image already belongs to a case");
    }
}
