package se.kommunfix.user;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Accounts API (docs/api-accounts.md): a CSRF token, registration and login. Logout is Spring
 * Security's own ({@code POST /api/auth/logout}, {@link SecurityConfiguration}). Every POST here
 * needs the CSRF header; login and registration accept only JSON.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AccountService accounts;
    private final LoginSessions sessions;

    AuthController(AccountService accounts, LoginSessions sessions) {
        this.accounts = accounts;
        this.sessions = sessions;
    }

    /** Makes sure the browser has an {@code XSRF-TOKEN} cookie (the frontend calls it at start). */
    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken(); // loading the token writes the cookie
        return ResponseEntity.noContent().build();
    }

    /** A new CITIZEN account, logged in at once (D6). */
    @PostMapping(value = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> register(
            @Valid @RequestBody RegisterRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        AccountPrincipal principal = accounts.register(body.email(), body.password());
        sessions.start(principal, request, response);
        return ResponseEntity.created(URI.create("/api/me")).body(AccountResponse.from(principal));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountResponse login(
            @Valid @RequestBody LoginRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        AccountPrincipal principal = accounts.authenticate(body.email(), body.password());
        sessions.start(principal, request, response);
        return AccountResponse.from(principal);
    }
}
