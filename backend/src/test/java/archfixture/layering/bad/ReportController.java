package archfixture.layering.bad;

import org.springframework.web.bind.annotation.RestController;

/** Violation: a controller talking to a repository directly. */
@RestController
public class ReportController {

    private final ReportRepository repository = new ReportRepository();

    public Object repository() {
        return repository;
    }
}
