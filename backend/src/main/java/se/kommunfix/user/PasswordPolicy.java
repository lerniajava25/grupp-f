package se.kommunfix.user;

import java.nio.charset.StandardCharsets;

/**
 * What a password must be (docs/security.md): 12–64 characters, and at most 72 bytes in UTF-8,
 * because bcrypt ignores everything after 72 bytes. No composition rules (NIST SP 800-63B).
 */
final class PasswordPolicy {

    static final int MIN_LENGTH = 12;
    static final int MAX_LENGTH = 64;
    static final int MAX_BYTES = 72;

    static boolean isAcceptable(String password) {
        if (password == null) {
            return false;
        }
        int length = password.codePointCount(0, password.length());
        return length >= MIN_LENGTH
                && length <= MAX_LENGTH
                && password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    private PasswordPolicy() {}
}
