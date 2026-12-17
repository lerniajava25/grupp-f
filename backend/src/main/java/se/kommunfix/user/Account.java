package se.kommunfix.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * An account: one row in {@code users} (migration V7). The email is stored lower-case, the password
 * only as Spring Security's encoded hash. {@code failedLogins} and {@code lockedUntil} are the
 * lockout after repeated failed logins.
 */
@Entity
@Table(name = "users")
public class Account implements Persistable<UUID> {

    /** Made here, so a new account has its id before it is saved. */
    @Id private UUID id;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Role role;

    @Column(nullable = false)
    private int failedLogins;

    private Instant lockedUntil;

    @Column(nullable = false)
    private Instant createdAt;

    /** True until saved or loaded, so Spring Data inserts instead of merging (Persistable). */
    @Transient private boolean isNew = true;

    /** Only for JPA. */
    protected Account() {}

    /**
     * @param email already normalised (lower-case)
     * @param passwordHash already encoded
     */
    public Account(String email, String passwordHash, Role role, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        isNew = false;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public int getFailedLogins() {
        return failedLogins;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** Whether the account is locked at {@code now}. */
    public boolean isLockedAt(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    /**
     * One more failed login. The {@code maxFailures}-th in a row locks the account until {@code now
     * + lock} and starts the count again, so after the lock ends there are {@code maxFailures} new
     * tries.
     */
    public void recordFailedLogin(Instant now, int maxFailures, Duration lock) {
        failedLogins++;
        if (failedLogins >= maxFailures) {
            lockedUntil = now.plus(lock).truncatedTo(ChronoUnit.MICROS);
            failedLogins = 0;
        }
    }

    /** A correct login: no failures, no lock. */
    public void recordSuccessfulLogin() {
        failedLogins = 0;
        lockedUntil = null;
    }

    AccountPrincipal toPrincipal() {
        return new AccountPrincipal(id, email, role);
    }

    @Override
    public String toString() {
        // Never the email or the hash.
        return "Account[" + id + ", " + role + "]";
    }
}
