package se.kommunfix.road;

import java.util.Optional;

/** Finds the road at a position: implemented by {@link RoadOwnerService}. */
@FunctionalInterface
public interface RoadLookup {

    /**
     * The road nearest to a WGS84 position (decimal degrees, already range-checked), if one is
     * close enough. Empty if there is none.
     */
    Optional<Road> findNear(double latitude, double longitude);
}
