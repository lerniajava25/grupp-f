package se.kommunfix.user;

/**
 * What an account may do. CITIZEN comes from registration; STAFF only from configuration at startup
 * ({@link StaffAccountInitializer}), never through the API.
 */
public enum Role {
    CITIZEN,
    STAFF;

    /** The Spring Security authority, e.g. ROLE_STAFF (for {@code hasRole("STAFF")}). */
    String authority() {
        return "ROLE_" + name();
    }
}
