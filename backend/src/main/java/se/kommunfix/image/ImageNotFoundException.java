package se.kommunfix.image;

/** No stored image has this key. */
class ImageNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    ImageNotFoundException() {
        super("There is no image with this key.");
    }
}
