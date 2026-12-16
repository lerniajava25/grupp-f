package se.kommunfix.cases;

import se.kommunfix.road.Road;
import se.kommunfix.road.RoadOwner;

/**
 * Who a case is sent to (docs/api-cases.md), never with the address.
 *
 * @param name "Trafikverket" or the municipality's name, e.g. "Göteborg"
 * @param roadOwner who maintains the road at the position; null if the case is not about a road,
 *     there is no road within 25 m, or the owner is unknown
 * @param roadNumber e.g. "40", "E6.20" or "27/40"; null if there is none
 */
public record RecipientResponse(String name, RoadOwner roadOwner, String roadNumber) {

    /** Trafikverket on a state road, otherwise the municipality; {@code road} may be null. */
    static RecipientResponse of(String municipalityName, Road road) {
        if (road == null) {
            return new RecipientResponse(municipalityName, null, null);
        }
        String name = road.owner() == RoadOwner.STATE ? Trafikverket.NAME : municipalityName;
        return new RecipientResponse(name, road.owner(), road.roadNumber());
    }

    /** Null for a case that has no recipient (a case from before V6 outside every municipality). */
    static RecipientResponse from(Case found) {
        String name = found.getRecipientName();
        return name == null
                ? null
                : new RecipientResponse(name, found.getRoadOwner(), found.getRoadNumber());
    }
}
