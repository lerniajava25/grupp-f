package se.kommunfix.verification;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * Hashes a code with HMAC-SHA-256 under a random key that exists only in this backend's memory. A
 * copy of the database alone cannot reveal a code: there are only a million codes, so a plain hash
 * would be guessed in a moment. The price: codes sent before a restart no longer work (they are
 * valid for ten minutes anyway), and every backend instance has its own key.
 */
@Component
final class CodeHasher {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKey key;

    CodeHasher() {
        try {
            KeyGenerator generator = KeyGenerator.getInstance(ALGORITHM);
            generator.init(256);
            this.key = generator.generateKey();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA-256 is not available", e);
        }
    }

    /** The hash of a code for an address (the address binds the code to it). 32 bytes. */
    byte[] hash(String email, String code) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal((email + "\n" + code).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA-256 is not available", e);
        }
    }

    /** Compares in constant time, so the time taken says nothing about the code. */
    boolean matches(String email, String code, byte[] expected) {
        return MessageDigest.isEqual(hash(email, code), expected);
    }
}
