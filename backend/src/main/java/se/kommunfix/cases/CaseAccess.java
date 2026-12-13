package se.kommunfix.cases;

/**
 * The one rule for opening a case (docs/security.md §4): the owning CITIZEN, or the holder of the
 * case's key. A case from before migration V8 has neither and is open to no one through the API.
 * Staff do not open cases here; they have their own endpoints (D9).
 */
final class CaseAccess {

    static boolean allows(Case reported, CaseProof proof) {
        if (reported.getOwnerId() != null) {
            return reported.getOwnerId().equals(proof.citizenId());
        }
        byte[] keyHash = reported.keyHash();
        if (keyHash == null) {
            return false;
        }
        for (String key : proof.keys()) {
            if (CaseKey.matches(key, keyHash)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @throws CaseNotFoundException if the proof does not open the case, the same as an unknown id
     */
    static Case require(Case reported, CaseProof proof) {
        if (!allows(reported, proof)) {
            throw new CaseNotFoundException();
        }
        return reported;
    }

    private CaseAccess() {}
}
