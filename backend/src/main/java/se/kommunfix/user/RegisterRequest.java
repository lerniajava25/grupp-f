package se.kommunfix.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The JSON body of POST /api/auth/register. There is no role field: registration always creates a
 * CITIZEN. The password is also checked against {@link PasswordPolicy} (72 bytes).
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotNull @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH)
                String password) {

    @Override
    public String toString() {
        return "RegisterRequest[…]"; // never the email or the password
    }
}
