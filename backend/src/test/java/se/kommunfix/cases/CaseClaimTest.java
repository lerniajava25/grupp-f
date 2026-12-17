package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;

/** {@link Case#claimBy}: an anonymous case moves into an account, its key stops working. */
class CaseClaimTest {

    private static Case anonymousCase() {
        Case reported =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID());
        reported.protectWithKeyHash(CaseKey.hash(CaseKey.generate()));
        return reported;
    }

    @Test
    void claimingMakesTheAccountTheOwnerAndClearsTheKey() {
        Case reported = anonymousCase();
        UUID account = UUID.randomUUID();

        reported.claimBy(account);

        assertThat(reported.getOwnerId()).isEqualTo(account);
        assertThat(reported.keyHash()).isNull();
    }

    @Test
    void anOwnedCaseCannotBeClaimed() {
        Case reported = anonymousCase();
        UUID first = UUID.randomUUID();
        reported.claimBy(first);

        assertThatThrownBy(() -> reported.claimBy(UUID.randomUUID()))
                .isInstanceOf(CaseAlreadyOwnedException.class);
        assertThat(reported.getOwnerId()).isEqualTo(first);
    }

    @Test
    void aCaseWithoutAKeyCannotBeClaimed() {
        Case old =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID());

        assertThatThrownBy(() -> old.claimBy(UUID.randomUUID()))
                .isInstanceOf(CaseNotFoundException.class);
        assertThat(old.getOwnerId()).isNull();
    }

    @Test
    void claimingWorksInEveryStatus() {
        for (CaseStatus status :
                new CaseStatus[] {CaseStatus.SUBMITTED, CaseStatus.NEEDS_ATTENTION}) {
            Case reported = anonymousCase();
            reported.changeStatusTo(CaseStatus.SUBMITTED);
            if (status == CaseStatus.NEEDS_ATTENTION) {
                reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
            }
            UUID account = UUID.randomUUID();

            reported.claimBy(account);

            assertThat(reported.getOwnerId()).isEqualTo(account);
            assertThat(reported.getStatus()).isEqualTo(status);
        }
    }
}
