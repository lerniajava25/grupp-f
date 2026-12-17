package se.kommunfix.user;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The first staff account ({@code kommunfix.staff.*} from KOMMUNFIX_STAFF_EMAIL and
 * KOMMUNFIX_STAFF_PASSWORD, never in git). Both empty: no staff account.
 */
@ConfigurationProperties("kommunfix.staff")
public record StaffProperties(String email, String password) {

    boolean emailSet() {
        return email != null && !email.isBlank();
    }

    boolean passwordSet() {
        return password != null && !password.isEmpty();
    }

    @Override
    public String toString() {
        return "StaffProperties[email "
                + (emailSet() ? "set" : "empty")
                + ", password "
                + (passwordSet() ? "set" : "empty")
                + "]";
    }
}
