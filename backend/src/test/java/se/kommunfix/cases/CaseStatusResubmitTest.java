package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Staff "send again" (Block E): a NEEDS_ATTENTION case may become SUBMITTED again, and nothing
 * else. NEEDS_ATTENTION → SENT is covered by {@link CaseStatusNeedsAttentionTest}.
 */
class CaseStatusResubmitTest {

    @Test
    void needsAttentionCanBeSubmittedAgain() {
        assertThat(CaseStatus.NEEDS_ATTENTION.canChangeTo(CaseStatus.SUBMITTED)).isTrue();
    }

    @Test
    void needsAttentionCannotFailDeliveryWithoutAnAttempt() {
        assertThat(CaseStatus.NEEDS_ATTENTION.canChangeTo(CaseStatus.DELIVERY_FAILED)).isFalse();
    }

    @Test
    void needsAttentionCannotGoBackToDraft() {
        assertThat(CaseStatus.NEEDS_ATTENTION.canChangeTo(CaseStatus.DRAFT)).isFalse();
    }
}
