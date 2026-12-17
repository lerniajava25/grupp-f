package se.kommunfix.user;

/** The logged-in account as the API returns it: email and role, never the id or the hash. */
public record AccountResponse(String email, Role role) {

    static AccountResponse from(AccountPrincipal principal) {
        return new AccountResponse(principal.email(), principal.role());
    }
}
