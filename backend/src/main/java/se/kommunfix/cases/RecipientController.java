package se.kommunfix.cases;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Who a case would be sent to, before it is created (docs/api-cases.md): Trafikverket for a road
 * case on a state road, otherwise the municipality. Public and read-only; talks only to {@link
 * CaseService} (ArchUnit). Errors become problem responses in {@link RecipientProblemHandler}.
 */
@RestController
@RequestMapping("/api/recipients")
public class RecipientController {

    private final CaseService service;

    public RecipientController(CaseService service) {
        this.service = service;
    }

    /** POST, so the position stays out of the URL. */
    @PostMapping("/lookup")
    public RecipientResponse lookup(@Valid @RequestBody RecipientLookupRequest request) {
        return service.recipient(request.latitude(), request.longitude(), request.knownCategory());
    }
}
