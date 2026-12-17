package se.kommunfix.user;

/** Registration with an email that already has an account. Becomes 409 (AccountProblemHandler). */
public class EmailTakenException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public EmailTakenException() {
        super("An account with this email already exists.");
    }
}
