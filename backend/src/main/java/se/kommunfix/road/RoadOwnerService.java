package se.kommunfix.road;

import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers "which road is this, and who maintains it?" from NVDB's data (migration V8,
 * docs/api-road-owners.md). Stores nothing and logs nothing: a position is personal data.
 */
@Service
public class RoadOwnerService implements RoadLookup {

    /** A road farther away than this is not the road the case is about. */
    static final int MAX_DISTANCE_METRES = 25;

    private final RoadSegmentRepository repository;

    public RoadOwnerService(RoadSegmentRepository repository) {
        this.repository = repository;
    }

    /** The nearest road within 25 m; an owner type we do not know becomes a null owner. */
    @Override
    @Transactional(readOnly = true)
    public Optional<Road> findNear(double latitude, double longitude) {
        return repository
                .findNearest(latitude, longitude, MAX_DISTANCE_METRES)
                .map(segment ->
                        new Road(
                                RoadOwner.fromCode(segment.getOwner()).orElse(null),
                                segment.getRoadNumber()));
    }
}
