package se.kommunfix.user;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The logged-in account (docs/api-accounts.md). Only for a session ({@link SecurityConfiguration}).
 */
@RestController
@RequestMapping("/api/me")
public class MeController {

    @GetMapping
    public AccountResponse me(@AuthenticationPrincipal AccountPrincipal principal) {
        return AccountResponse.from(principal);
    }
}
