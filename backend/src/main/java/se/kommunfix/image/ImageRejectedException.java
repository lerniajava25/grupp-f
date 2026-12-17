package se.kommunfix.image;

/**
 * The AI saw a recognisable face or a readable licence plate in the image, so it is not kept: on an
 * upload nothing is stored, on "Kör AI igen" the stored image is deleted. Answered with 422.
 */
public class ImageRejectedException extends RuntimeException {

    public ImageRejectedException() {
        super("The image shows a recognisable face or a readable licence plate");
    }
}
