package se.kommunfix.municipality;

/**
 * Test-only municipalities, shared by the tests of this package, so a test controls its own
 * borders: squares in the open Baltic Sea, 89 km from Gotland and outside Swedish waters, 64.7 km
 * from the nearest real municipality of migration V5, where no real municipality will ever be.
 * Their codes (99xx) are not real municipality codes.
 */
final class TestMunicipalities {

    /** The centre of the test area: open sea, inside Sweden's search area. */
    static final double LATITUDE = 56.5;

    static final double LONGITUDE = 19.5;

    /** 5 km south of the centre: still open sea, outside every test square. */
    static final double SEA_LATITUDE = 56.455;

    private TestMunicipalities() {}

    /**
     * SQL that inserts a test municipality covering a 2 km high box around the centre, from {@code
     * westMetres} to {@code eastMetres} east of it (negative = west). Two boxes that meet at 0
     * share a border through the centre.
     */
    static String insertBox(String code, String name, int westMetres, int eastMetres) {
        return "insert into municipalities (code, name, contact_email, boundary)"
                + " select '%s', '%s', 'kommun-%s@kommunfix.example',".formatted(code, name, code)
                + " ST_Multi(ST_MakeEnvelope(ST_X(c) + %d, ST_Y(c) - 1000, ST_X(c) + %d,"
                        .formatted(westMetres, eastMetres)
                + " ST_Y(c) + 1000, 3006))"
                + " from (select ST_Transform(ST_SetSRID(ST_MakePoint(%s, %s), 4326), 3006) c) t"
                        .formatted(LONGITUDE, LATITUDE);
    }
}
