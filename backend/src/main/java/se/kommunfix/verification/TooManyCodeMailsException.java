package se.kommunfix.verification;

import java.time.Duration;

/** Three code mails to the address in the last ten minutes; the next one is possible after this. */
public class TooManyCodeMailsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Duration retryAfter;

    public TooManyCodeMailsException(Duration retryAfter) {
        super("Too many code mails to this address; try again later");
        this.retryAfter = retryAfter;
    }

    /** How long until the oldest code mail no longer counts; at least one second. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
