package se.kommunfix.cases;

public enum CaseStatus {
    DRAFT,
    SUBMITTED,
    SENT,
    DELIVERY_FAILED;

    public boolean canChangeTo(CaseStatus next) {
        if (this == DRAFT && next == SUBMITTED) {
            return true;
        }
        if (this == SUBMITTED && next == SENT) {
            return true;
        }
        if (this == SUBMITTED && next == DELIVERY_FAILED) {
            return true;
        }
        if (this == DELIVERY_FAILED && next == SENT) {
            return true;
        }
        return false;
    }
}
