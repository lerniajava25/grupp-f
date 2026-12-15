package se.kommunfix.cases;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Who reported a case: the {@code reporter_*} columns of {@code cases} (migration V7). Personal
 * data (docs/security.md): goes only to the municipality with the case, never into a log, an API
 * response or the AI. {@link #toString()} shows nothing.
 */
@Embeddable
public class Reporter {

    @Column(name = "reporter_first_name", length = 100)
    private String firstName;

    @Column(name = "reporter_last_name", length = 100)
    private String lastName;

    @Column(name = "reporter_email", length = 254)
    private String email;

    @Column(name = "reporter_phone", length = 30)
    private String phone;

    @Column(name = "reporter_address", length = 200)
    private String address;

    /** Only for JPA. */
    protected Reporter() {}

    /**
     * @param phone null if not given
     * @param address null if not given
     */
    public Reporter(String firstName, String lastName, String email, String phone, String address) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.phone = phone;
        this.address = address;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getAddress() {
        return address;
    }

    @Override
    public String toString() {
        return "Reporter[hidden]";
    }
}
