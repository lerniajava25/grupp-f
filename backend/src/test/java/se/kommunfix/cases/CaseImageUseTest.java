package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import se.kommunfix.ai.Category;

/** Whether an image already belongs to a case, against the real test database. Rolled back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(CaseImageUse.class)
class CaseImageUseTest {

    @Autowired private CaseRepository repository;
    @Autowired private CaseImageUse use;

    private UUID saveCaseWithImage() {
        UUID imageKey = UUID.randomUUID();
        repository.saveAndFlush(
                new Case(
                        "Potthål",
                        "Ett djupt hål i körbanan.",
                        Category.STREETS,
                        57.70,
                        11.97,
                        imageKey,
                        null,
                        CaseReporterTest.ANNA));
        return imageKey;
    }

    @Test
    void anImageOfACaseBelongsToACase() {
        UUID imageKey = saveCaseWithImage();

        assertThat(use.belongsToACase(imageKey.toString())).isTrue();
    }

    @Test
    void anImageWithoutACaseDoesNot() {
        saveCaseWithImage();

        assertThat(use.belongsToACase(UUID.randomUUID().toString())).isFalse();
    }
}
