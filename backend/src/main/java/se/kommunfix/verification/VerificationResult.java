package se.kommunfix.verification;

/** The answer to a confirmed code ({@link VerificationService#confirm}). */
public enum VerificationResult {
    /** The code was right: the address is verified, and the code cannot be used again. */
    VERIFIED,
    /** Not the code of the address. The attempt counts. */
    WRONG_CODE,
    /** The code is older than ten minutes, already used, or there is none: ask for a new one. */
    EXPIRED,
    /** Five wrong attempts: this code no longer works, even the right one. Ask for a new one. */
    TOO_MANY_ATTEMPTS
}
