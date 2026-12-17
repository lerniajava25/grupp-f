package se.kommunfix.cases;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The case key of an anonymous reporter (docs/security.md §4): 256 random bits, sent once in the
 * {@value #COOKIE} cookie. Only its SHA-256 is stored; a plain hash is enough because the key is
 * long and random (slow password hashes are for short, human-chosen passwords). Never logged.
 */
final class CaseKey {

    /** The cookie's name; its path is the case's URL, so one key opens one case. */
    static final String COOKIE = "KF_CASE_KEY";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int BYTES = 32;

    /** A new key: 32 random bytes in URL-safe base64 without padding (43 characters). */
    static String generate() {
        byte[] bytes = new byte[BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** SHA-256 of the key (32 bytes). */
    static byte[] hash(String key) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
        }
    }

    /** Whether {@code key} is the key of {@code storedHash}, compared in constant time. */
    static boolean matches(String key, byte[] storedHash) {
        if (key == null || key.isEmpty() || storedHash == null) {
            return false;
        }
        return MessageDigest.isEqual(hash(key), storedHash);
    }

    private CaseKey() {}
}
