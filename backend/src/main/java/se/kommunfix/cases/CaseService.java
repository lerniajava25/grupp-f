package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import se.kommunfix.ai.Category;

/**
 * Creates and reads cases. The only class that uses {@link CaseRepository}; the controller talks to
 * this service (ArchUnit). Field formats are already checked on {@link CreateCaseRequest}.
 */
@Service
public class CaseService {

    private final CaseRepository repository;

    public CaseService(CaseRepository repository) {
        this.repository = repository;
    }

    /**
     * Saves a new draft case.
     *
     * @throws UnknownCategoryException if the category is not a known category name
     */
    @Transactional
    public CaseResponse create(CreateCaseRequest request) {
        Category category =
                Category.fromText(request.category()).orElseThrow(UnknownCategoryException::new);
        Case newCase =
                new Case(
                        request.title(),
                        request.description(),
                        category,
                        request.latitude(),
                        request.longitude(),
                        UUID.fromString(request.imageKey()));
        return CaseResponse.from(repository.save(newCase));
    }

    /**
     * @throws CaseNotFoundException if there is no case with this id
     */
    @Transactional(readOnly = true)
    public CaseResponse get(UUID id) {
        return repository
                .findById(id)
                .map(CaseResponse::from)
                .orElseThrow(CaseNotFoundException::new);
    }
}
