package se.kommunfix.cases;

/**
 * A new case and, for an anonymous reporter, its case key (null for a case owned by an account).
 * The key leaves the backend once, in a cookie, and is never stored.
 */
record CreatedCase(CaseResponse response, String key) {

    @Override
    public String toString() {
        return "CreatedCase[" + response.id() + "]"; // never the key
    }
}
