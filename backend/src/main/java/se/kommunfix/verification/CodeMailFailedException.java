package se.kommunfix.verification;

/** The code mail could not be sent. The message never contains the address or the code. */
public class CodeMailFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public CodeMailFailedException(String message) {
        super(message);
    }
}
