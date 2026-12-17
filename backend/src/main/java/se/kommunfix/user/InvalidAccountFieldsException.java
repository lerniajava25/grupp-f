package se.kommunfix.user;

import java.util.List;

/** Fields of an account request that break a rule. Becomes 400 naming the fields only. */
public class InvalidAccountFieldsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final List<String> fields;

    public InvalidAccountFieldsException(List<String> fields) {
        super("One or more fields are missing or invalid.");
        this.fields = List.copyOf(fields);
    }

    public List<String> fields() {
        return fields;
    }
}
