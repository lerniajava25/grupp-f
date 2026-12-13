package se.kommunfix.cases;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import se.kommunfix.user.AccountPrincipal;

/** The logged-in citizen's own cases (docs/api-cases.md). CITIZEN only (SecurityConfiguration). */
@RestController
public class MyCasesController {

    private final CaseService service;

    public MyCasesController(CaseService service) {
        this.service = service;
    }

    /** Newest first. */
    @GetMapping("/api/me/cases")
    public List<CaseResponse> mine(@AuthenticationPrincipal AccountPrincipal principal) {
        return service.mine(principal.id());
    }
}
