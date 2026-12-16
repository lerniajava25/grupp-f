package se.kommunfix.road;

/**
 * Test-only road segments in the open Baltic Sea (the same area as the municipality tests'
 * TestMunicipalities, far from every real road of migration V8), so a test controls its own roads.
 * Each segment is a straight north–south line {@code eastMetres} east of the centre (negative =
 * west), 400 m long. Their ids (9 000 000 and up) are far above the real ones.
 */
final class TestRoads {

    /** The centre of the test area: open sea, no real road within many kilometres. */
    static final double LATITUDE = 56.5;

    static final double LONGITUDE = 19.5;

    /** About one metre east–west at this latitude, in degrees of longitude. */
    private static final double DEGREES_PER_METRE_EAST =
            1 / (111_320 * Math.cos(Math.toRadians(56.5)));

    private TestRoads() {}

    /** The longitude {@code metres} east of the centre (negative = west). */
    static double eastOfCentre(double metres) {
        return LONGITUDE + metres * DEGREES_PER_METRE_EAST;
    }

    /** SQL that inserts a test segment; {@code owner} and {@code roadNumber} may be null. */
    static String insert(int id, String owner, String roadNumber, double eastMetres) {
        double longitude = eastOfCentre(eastMetres);
        return "insert into road_segments (id, owner, road_number, geom) values (%d, %s, %s,"
                        .formatted(9_000_000 + id, quoted(owner), quoted(roadNumber))
                + " ST_GeogFromText('LINESTRING(%s %s, %s %s)'))"
                        .formatted(longitude, LATITUDE - 0.0018, longitude, LATITUDE + 0.0018);
    }

    private static String quoted(String value) {
        return value == null ? "null" : "'" + value + "'";
    }
}
