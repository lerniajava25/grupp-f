package se.kommunfix.cases;

public enum CaseStatus {
    DRAFT,
    SUBMITTED,
    SENT,
    DELIVERY_FAILED,
    NEEDS_ATTENTION;

    public boolean canChangeTo(CaseStatus next) {
        if (this == DRAFT && next == SUBMITTED) {
            return true;
        }
        if (this == SUBMITTED && next == SENT) {
            return true;
        }
        if (this == SUBMITTED && next == NEEDS_ATTENTION) {
            return true;
        }
        if (this == SUBMITTED && next == DELIVERY_FAILED) {
            return true;
        }
        if (this == DELIVERY_FAILED && next == SENT) {
            return true;
        }
        if (this == DELIVERY_FAILED && next == NEEDS_ATTENTION) {
            return true;
        }
        if (this == NEEDS_ATTENTION && next == SUBMITTED) {
            return true;
        }
        return false;
    }
}
