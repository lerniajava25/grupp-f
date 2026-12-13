package se.kommunfix.user;

import jakarta.validation.constraints.NotNull;

/** The JSON body of POST /api/auth/login. */
public record LoginRequest(@NotNull String email, @NotNull String password) {

    @Override
    public String toString() {
        return "LoginRequest[…]"; // never the email or the password
    }
}
