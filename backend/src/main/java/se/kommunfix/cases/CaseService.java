package se.kommunfix.cases;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.municipality.MunicipalityService;

/**
 * Creates and reads cases. The only class that uses {@link CaseRepository}; the controller talks to
 * this service (ArchUnit). Field formats are already checked on {@link CreateCaseRequest}.
 */
@Service
public class CaseService {

    private final CaseRepository repository;
    private final MunicipalityService municipalities;

    public CaseService(CaseRepository repository, MunicipalityService municipalities) {
        this.repository = repository;
        this.municipalities = municipalities;
    }

    /**
     * Saves a new draft case in the municipality at its position.
     *
     * @throws PositionOutsideMunicipalityException if no municipality covers the position (also
     *     names the category if that is unknown too)
     * @throws UnknownCategoryException if the category is not a known category name
     */
    @Transactional
    public CaseResponse create(CreateCaseRequest request) {
        Optional<Category> category = Category.fromText(request.category());
        Municipality municipality =
                municipalities
                        .findAt(request.latitude(), request.longitude())
                        .orElseThrow(
                                () -> new PositionOutsideMunicipalityException(category.isEmpty()));
        Case newCase =
                new Case(
                        request.title(),
                        request.description(),
                        category.orElseThrow(UnknownCategoryException::new),
                        request.latitude(),
                        request.longitude(),
                        UUID.fromString(request.imageKey()),
                        municipality,
                        reporter(request.reporter()));
        return CaseResponse.from(repository.save(newCase));
    }

    /** The reporter as stored: trimmed, and a blank phone or address is missing. */
    private static Reporter reporter(ReporterRequest request) {
        return new Reporter(
                request.firstName().strip(),
                request.lastName().strip(),
                request.email().strip(),
                optional(request.phone()),
                optional(request.address()));
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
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

    /**
     * The case's history, oldest first. Read inside the transaction, because the events are loaded
     * from the database only when they are first used (lazy loading).
     *
     * @throws CaseNotFoundException if there is no case with this id
     */
    @Transactional(readOnly = true)
    public List<CaseEventResponse> events(UUID id) {
        Case found = repository.findById(id).orElseThrow(CaseNotFoundException::new);
        return found.getEvents().stream().map(CaseEventResponse::from).toList();
    }
}
