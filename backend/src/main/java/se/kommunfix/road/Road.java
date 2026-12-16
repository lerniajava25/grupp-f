package se.kommunfix.road;

/**
 * The road at a position.
 *
 * @param owner who maintains it; null if NVDB gives an owner type we do not know
 * @param roadNumber as on signs, e.g. "E6", "E6.20", "40", or "27/40" where two roads share it;
 *     null for most streets
 */
public record Road(RoadOwner owner, String roadNumber) {}
