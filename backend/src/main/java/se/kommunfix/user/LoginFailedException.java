package se.kommunfix.user;

/**
 * A login that did not succeed: a wrong password, an unknown email or a locked account. Always the
 * same message, so the answer never reveals which (or whether the account exists). Becomes 401.
 */
public class LoginFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public LoginFailedException() {
        super("Wrong email or password, or the account is temporarily locked.");
    }
}
