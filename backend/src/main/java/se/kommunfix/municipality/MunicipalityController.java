package se.kommunfix.municipality;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Municipality API (docs/api-municipalities.md). Public and read-only. Talks only to {@link
 * MunicipalityService} (ArchUnit). Errors become problem responses in {@link
 * MunicipalityProblemHandler}.
 */
@RestController
@RequestMapping("/api/municipalities")
public class MunicipalityController {

    private final MunicipalityService service;

    public MunicipalityController(MunicipalityService service) {
        this.service = service;
    }

    /** Which municipality is this position in? POST, so the position stays out of the URL. */
    @PostMapping("/lookup")
    public MunicipalityResponse lookup(@Valid @RequestBody MunicipalityLookupRequest request) {
        return service.lookup(request.latitude(), request.longitude());
    }
}
