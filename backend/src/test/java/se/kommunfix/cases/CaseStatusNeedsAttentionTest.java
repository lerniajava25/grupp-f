package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CaseStatusNeedsAttentionTest {

    @Test
    void failedDeliveryCanNeedAttention() {
        assertThat(CaseStatus.DELIVERY_FAILED.canChangeTo(CaseStatus.NEEDS_ATTENTION)).isTrue();
    }

    @Test
    void submittedMayNeedAttention() {
        assertThat(CaseStatus.SUBMITTED.canChangeTo(CaseStatus.NEEDS_ATTENTION)).isTrue();
    }

    @Test
    void draftCannotChangeStatusToNeedAttention() {
        assertThat(CaseStatus.DRAFT.canChangeTo(CaseStatus.NEEDS_ATTENTION)).isFalse();
    }

    @Test
    void sentCannotNeedAttention() {
        assertThat(CaseStatus.SENT.canChangeTo(CaseStatus.NEEDS_ATTENTION)).isFalse();
    }

    @Test
    void needAttentionCannotBeSent() {
        assertThat(CaseStatus.NEEDS_ATTENTION.canChangeTo(CaseStatus.SENT)).isFalse();
    }
}
