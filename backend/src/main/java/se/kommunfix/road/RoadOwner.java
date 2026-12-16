package se.kommunfix.road;

import java.util.Optional;

/** Who maintains a road (väghållare in NVDB), as stored in road_segments.owner (migration V8). */
public enum RoadOwner {
    /** Statlig: Trafikverket. */
    STATE,
    /** Kommunal: the municipality. */
    MUNICIPAL,
    /** Enskild: e.g. a road association (vägförening) or a private owner. */
    PRIVATE;

    /** The owner for a stored code; empty for null or an unknown code. */
    static Optional<RoadOwner> fromCode(String code) {
        for (RoadOwner owner : values()) {
            if (owner.name().equals(code)) {
                return Optional.of(owner);
            }
        }
        return Optional.empty();
    }
}
