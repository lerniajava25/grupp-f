package se.kommunfix.cases;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import se.kommunfix.user.AccountPrincipal;

/**
 * Email verification of a case's reporter (docs/api-cases.md): send a code, confirm it (which
 * submits the case). Talks only to {@link CaseVerificationService} (ArchUnit). Errors become
 * problem responses in {@link CaseProblemHandler}. Only the case's reporter gets this far: its
 * owner or the holder of its case key ({@link CaseAccess}); anyone else gets 404, as for an unknown
 * case. Logged in or not, the reporter confirms the address with a code: accounts have no email
 * verification of their own.
 */
@RestController
@RequestMapping("/api/cases/{id}/verification")
public class CaseVerificationController {

    private final CaseVerificationService service;

    public CaseVerificationController(CaseVerificationService service) {
        this.service = service;
    }

    /** 202: a code is on its way to the reporter's email address. */
    @PostMapping
    public ResponseEntity<Void> requestCode(
            @PathVariable UUID id,
            HttpServletRequest http,
            @AuthenticationPrincipal AccountPrincipal principal) {
        service.requestCode(id, CaseProof.of(http, principal));
        return ResponseEntity.accepted().build();
    }

    /** 200 with the case, now SUBMITTED, if the code is right. */
    @PostMapping("/confirm")
    public CaseResponse confirm(
            @PathVariable UUID id,
            @Valid @RequestBody ConfirmCodeRequest request,
            HttpServletRequest http,
            @AuthenticationPrincipal AccountPrincipal principal) {
        return service.confirm(id, request.code(), CaseProof.of(http, principal));
    }
}
