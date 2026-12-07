package se.kommunfix.municipality;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One of Sweden's municipalities (table {@code municipalities}, migration V3). Rows come only from
 * migrations; the application never changes them. The {@code boundary} column is deliberately not
 * mapped: it is only used inside the database ({@link MunicipalityRepository#findCovering}), so
 * loading a municipality never loads its polygon, and no spatial library is needed in Java.
 */
@Entity
@Table(name = "municipalities")
public class Municipality {

    /** The four-digit kommunkod, e.g. "1480". */
    @Id
    @Column(length = 4)
    private String code;

    @Column(nullable = false, length = 64)
    private String name;

    /** Where cases are sent. Always a placeholder under kommunfix.example for now (V3 CHECK). */
    @Column(nullable = false, length = 254)
    private String contactEmail;

    /** Only for JPA. */
    protected Municipality() {}

    /** Only for tests: real rows come from migrations. */
    Municipality(String code, String name, String contactEmail) {
        this.code = code;
        this.name = name;
        this.contactEmail = contactEmail;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getContactEmail() {
        return contactEmail;
    }
}
