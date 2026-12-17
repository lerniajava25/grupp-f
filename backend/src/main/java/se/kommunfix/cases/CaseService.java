package se.kommunfix.cases;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.municipality.MunicipalityService;
import se.kommunfix.road.Road;
import se.kommunfix.road.RoadLookup;

/**
 * Creates and reads cases. The only class that uses {@link CaseRepository}; the controller talks to
 * this service (ArchUnit). Field formats are already checked on {@link CreateCaseRequest}.
 */
@Service
public class CaseService {

    /**
     * Categories about roads: only these look for the road at the position, and on a state road
     * they go to Trafikverket (docs/api-road-owners.md). Every other category goes to the
     * municipality.
     */
    static final Set<Category> ROAD_CATEGORIES =
            Set.copyOf(
                    EnumSet.of(
                            Category.STREETS,
                            Category.STREET_LIGHTING,
                            Category.SIGNS,
                            Category.SNOW));

    private final CaseRepository repository;
    private final MunicipalityService municipalities;
    private final RoadLookup roads;

    @Autowired
    public CaseService(
            CaseRepository repository, MunicipalityService municipalities, RoadLookup roads) {
        this.repository = repository;
        this.municipalities = municipalities;
        this.roads = roads;
    }

    /** Without road data: every case goes to its municipality. */
    public CaseService(CaseRepository repository, MunicipalityService municipalities) {
        this(repository, municipalities, (latitude, longitude) -> Optional.empty());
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
        Category known = category.orElseThrow(UnknownCategoryException::new);
        Case newCase =
                new Case(
                        request.title(),
                        request.description(),
                        known,
                        request.latitude(),
                        request.longitude(),
                        UUID.fromString(request.imageKey()),
                        municipality,
                        reporter(request.reporter()),
                        roadAt(known, request.latitude(), request.longitude()));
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
     * Who a case with this category at this position would be sent to, without creating it.
     *
     * @throws PositionOutsideMunicipalityException if no municipality covers the position
     */
    @Transactional(readOnly = true)
    public RecipientResponse recipient(double latitude, double longitude, Category category) {
        Municipality municipality =
                municipalities
                        .findAt(latitude, longitude)
                        .orElseThrow(() -> new PositionOutsideMunicipalityException(false));
        return RecipientResponse.of(municipality.getName(), roadAt(category, latitude, longitude));
    }

    /** The road within 25 m for a road category; null for other categories or no road. */
    private Road roadAt(Category category, double latitude, double longitude) {
        if (!ROAD_CATEGORIES.contains(category)) {
            return null;
        }
        return roads.findNear(latitude, longitude).orElse(null);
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
     * @throws CaseNotFoundException if there is no case with this id, or the proof does not open it
     */
    @Transactional(readOnly = true)
    public CaseResponse get(UUID id, CaseProof proof) {
        Case found = repository.findById(id).orElseThrow(CaseNotFoundException::new);
        return CaseResponse.from(CaseAccess.require(found, proof));
    }

    /**
     * Moves an anonymous case into the citizen's account: the proof must hold the case's key
     * (constant-time check, {@link CaseAccess}). The row is locked, so two claims at once give one
     * owner. Works in any status. Nothing is logged (the proof holds keys).
     *
     * @throws CaseNotFoundException if there is no case with this id, the proof's keys do not open
     *     it, or another account owns it (never a hint that the case exists)
     * @throws CaseAlreadyOwnedException if the case is already in the caller's account
     * @throws IllegalArgumentException if the proof is not a citizen's (the security layer only
     *     lets a CITIZEN through)
     */
    @Transactional
    public CaseResponse claim(UUID id, CaseProof proof) {
        if (proof.citizenId() == null) {
            throw new IllegalArgumentException("Only a logged-in citizen can claim a case.");
        }
        Case found = repository.findLockedById(id).orElseThrow(CaseNotFoundException::new);
        if (found.getOwnerId() != null) {
            if (found.getOwnerId().equals(proof.citizenId())) {
                throw new CaseAlreadyOwnedException();
            }
            throw new CaseNotFoundException();
        }
        CaseAccess.require(found, proof);
        found.claimBy(proof.citizenId());
        return CaseResponse.from(found);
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
