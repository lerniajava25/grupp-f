package se.kommunfix.cases;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Email verification of a case's reporter (docs/api-cases.md): send a code, confirm it (which
 * submits the case). Talks only to {@link CaseVerificationService} (ArchUnit). Errors become
 * problem responses in {@link CaseProblemHandler}.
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
    public ResponseEntity<Void> requestCode(@PathVariable UUID id) {
        service.requestCode(id);
        return ResponseEntity.accepted().build();
    }

    /** 200 with the case, now SUBMITTED, if the code is right. */
    @PostMapping("/confirm")
    public CaseResponse confirm(
            @PathVariable UUID id, @Valid @RequestBody ConfirmCodeRequest request) {
        return service.confirm(id, request.code());
    }
}
