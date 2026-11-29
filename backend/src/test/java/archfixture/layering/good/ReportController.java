package archfixture.layering.good;

import org.springframework.web.bind.annotation.RestController;

/** Allowed: a controller talking to a service. */
@RestController
public class ReportController {

    private final ReportService service = new ReportService();

    public Object service() {
        return service;
    }
}
