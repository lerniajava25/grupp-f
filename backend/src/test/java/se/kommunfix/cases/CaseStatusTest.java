package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CaseStatusTest {

    @Test
    void draftCanBeSubmitted() {
        assertThat(CaseStatus.DRAFT.canChangeTo(CaseStatus.SUBMITTED)).isTrue();
    }

    @Test
    void draftCannotBeSentWithoutApproval() {
        assertThat(CaseStatus.DRAFT.canChangeTo(CaseStatus.SENT)).isFalse();
    }

    @Test
    void submittedCanBeSent() {
        assertThat(CaseStatus.SUBMITTED.canChangeTo(CaseStatus.SENT)).isTrue();
    }

    @Test
    void submittedCanFailDelivery() {
        assertThat(CaseStatus.SUBMITTED.canChangeTo(CaseStatus.DELIVERY_FAILED)).isTrue();
    }

    @Test
    void failedDeliveryCanBeSentAgain() {
        assertThat(CaseStatus.DELIVERY_FAILED.canChangeTo(CaseStatus.SENT)).isTrue();
    }

    @Test
    void failedDeliveryCannotGoBackToDraft() {
        assertThat(CaseStatus.DELIVERY_FAILED.canChangeTo(CaseStatus.DRAFT)).isFalse();
    }

    @Test
    void sentCannotGoBackToDraft() {
        assertThat(CaseStatus.SENT.canChangeTo(CaseStatus.DRAFT)).isFalse();
    }
}
