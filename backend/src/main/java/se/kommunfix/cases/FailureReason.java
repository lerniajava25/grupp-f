package se.kommunfix.cases;

/**
 * Why a case's last delivery failed: a short code stored in {@code cases.last_failure} (migration
 * V11) and shown to staff as "Senaste fel" (the frontend has the Swedish texts). A fixed list:
 * never personal data, an address or a mail server's reply.
 */
public enum FailureReason {
    /** The recipient's mail server refused the address (permanent). */
    RECIPIENT_REJECTED,
    /** Another permanent refusal, e.g. of the message itself. */
    DELIVERY_REJECTED,
    /** The case's image is not in storage (permanent). */
    IMAGE_MISSING,
    /** Every automatic attempt failed. */
    ATTEMPTS_EXHAUSTED,
    /** The case has no municipality, so no recipient. */
    NO_MUNICIPALITY,
    /** An attempt failed and another one is booked. */
    TEMPORARY_ERROR
}
