package se.kommunfix.notification;

/**
 * What kind of failure a {@link DeliveryFailedException} is, for the code a case stores about its
 * last failed delivery. A fixed list on purpose: never an address or a server's reply.
 */
public enum DeliveryFailure {
    /** The mail server refused the recipient's address. */
    RECIPIENT_REJECTED,
    /** The case's image is not in storage. */
    IMAGE_MISSING,
    /** Anything else. */
    OTHER
}
