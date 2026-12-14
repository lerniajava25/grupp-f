package se.kommunfix.image;

/** Where the suggested position comes from. */
public enum LocationSource {
    /** GPS in the image. */
    EXIF,
    /** The device's position at the upload; the photo was taken just before. */
    DEVICE,
    /** No usable position: the user places the pin on the map. */
    NONE
}
