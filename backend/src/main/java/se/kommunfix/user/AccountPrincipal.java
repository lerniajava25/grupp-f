package se.kommunfix.user;

import java.io.Serializable;
import java.util.UUID;

/**
 * The logged-in account as kept in the session: id, email and role, never the password hash. A
 * change to the account (role, lock) shows only at the next login.
 */
public record AccountPrincipal(UUID id, String email, Role role) implements Serializable {

    private static final long serialVersionUID = 1L;

    @Override
    public String toString() {
        // Never the email: a principal may end up in a log line.
        return "AccountPrincipal[" + id + ", " + role + "]";
    }
}
