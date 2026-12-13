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
     * Saves a new draft case in the municipality at its position. A logged-in CITIZEN owns it;
     * anyone else gets a new case key, of which only the hash is stored.
     *
     * @throws PositionOutsideMunicipalityException if no municipality covers the position (also
     *     names the category if that is unknown too)
     * @throws UnknownCategoryException if the category is not a known category name
     */
    @Transactional
    public CreatedCase create(CreateCaseRequest request, CaseProof proof) {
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
                        municipality);
        String key = null;
        if (proof.citizenId() != null) {
            newCase.ownBy(proof.citizenId());
        } else {
            key = CaseKey.generate();
            newCase.protectWithKeyHash(CaseKey.hash(key));
        }
        return new CreatedCase(CaseResponse.from(repository.save(newCase)), key);
    }

    /**
     * @throws CaseNotFoundException if there is no case with this id, or the proof does not open it
     */
    @Transactional(readOnly = true)
    public CaseResponse get(UUID id, CaseProof proof) {
        Case found = repository.findById(id).orElseThrow(CaseNotFoundException::new);
        return CaseResponse.from(CaseAccess.require(found, proof));
    }

    /** The account's own cases, newest first. */
    @Transactional(readOnly = true)
    public List<CaseResponse> mine(UUID ownerId) {
        return repository.findByOwnerIdOrderByCreatedAtDescIdDesc(ownerId).stream()
                .map(CaseResponse::from)
                .toList();
    }

    /**
     * The case's history, oldest first. Read inside the transaction, because the events are loaded
     * from the database only when they are first used (lazy loading).
     *
     * @throws CaseNotFoundException if there is no case with this id, or the proof does not open it
     */
    @Transactional(readOnly = true)
    public List<CaseEventResponse> events(UUID id, CaseProof proof) {
        Case found = repository.findById(id).orElseThrow(CaseNotFoundException::new);
        return CaseAccess.require(found, proof).getEvents().stream()
                .map(CaseEventResponse::from)
                .toList();
    }
}
