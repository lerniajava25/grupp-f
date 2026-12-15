package se.kommunfix.verification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One code mail: a row in {@code email_verification} (migration V7). Holds the code's hash only.
 */
@Entity
@Table(name = "email_verification")
class EmailVerification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Written by the database (identity): the order rows were written in. */
    @Column(insertable = false, updatable = false)
    private Long seq;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false)
    private byte[] codeHash;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private int failedAttempts;

    private Instant verifiedAt;

    /** Only for JPA. */
    protected EmailVerification() {}

    EmailVerification(String email, byte[] codeHash, Instant createdAt, Instant expiresAt) {
        this.email = email;
        this.codeHash = codeHash.clone();
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    byte[] getCodeHash() {
        return codeHash.clone();
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    Instant getExpiresAt() {
        return expiresAt;
    }

    int getFailedAttempts() {
        return failedAttempts;
    }

    boolean isVerified() {
        return verifiedAt != null;
    }

    void countFailedAttempt() {
        failedAttempts++;
    }

    void markVerified(Instant now) {
        verifiedAt = now;
    }
}
