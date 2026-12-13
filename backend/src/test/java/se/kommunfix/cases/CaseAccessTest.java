package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;

/** The one rule for opening a case: its owner, or the holder of its key. Nothing else. */
class CaseAccessTest {

    private static Case aCase() {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                UUID.randomUUID());
    }

    @Test
    void theKeyHolderMayOpenACaseWithAKey() {
        String key = CaseKey.generate();
        Case reported = aCase();
        reported.protectWithKeyHash(CaseKey.hash(key));

        assertThat(CaseAccess.allows(reported, CaseProof.anonymous(List.of(key)))).isTrue();
        assertThat(CaseAccess.allows(reported, CaseProof.anonymous(List.of("x", key)))).isTrue();
        assertThat(CaseAccess.allows(reported, CaseProof.anonymous(List.of(CaseKey.generate()))))
                .isFalse();
        assertThat(CaseAccess.allows(reported, CaseProof.anonymous(List.of()))).isFalse();
    }

    @Test
    void theOwnerMayOpenAnOwnedCaseNoOneElse() {
        UUID owner = UUID.randomUUID();
        Case reported = aCase();
        reported.ownBy(owner);

        assertThat(CaseAccess.allows(reported, CaseProof.citizen(owner, List.of()))).isTrue();
        assertThat(CaseAccess.allows(reported, CaseProof.citizen(UUID.randomUUID(), List.of())))
                .isFalse();
        assertThat(CaseAccess.allows(reported, CaseProof.anonymous(List.of()))).isFalse();
    }

    @Test
    void aCaseWithNeitherOwnerNorKeyIsOpenToNoOne() {
        Case old = aCase(); // as a case from before migration V8

        assertThat(CaseAccess.allows(old, CaseProof.anonymous(List.of(CaseKey.generate()))))
                .isFalse();
        assertThat(CaseAccess.allows(old, CaseProof.citizen(UUID.randomUUID(), List.of())))
                .isFalse();
    }

    @Test
    void aCaseGetsOnlyOneProof() {
        Case reported = aCase();
        reported.ownBy(UUID.randomUUID());

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> reported.protectWithKeyHash(CaseKey.hash(CaseKey.generate())))
                .isInstanceOf(IllegalStateException.class);
    }
}
