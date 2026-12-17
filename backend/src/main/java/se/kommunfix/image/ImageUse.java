package se.kommunfix.image;

/**
 * Whether a stored image is already used by a case. Implemented by the case package, so that this
 * package does not depend on it. "Kör AI igen" is refused for such an image, which is never
 * deleted.
 */
@FunctionalInterface
public interface ImageUse {

    /**
     * @param objectKey a canonical UUID key (checked before)
     */
    boolean belongsToACase(String objectKey);
}
