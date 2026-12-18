package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.municipality.MunicipalityService;
import se.kommunfix.storage.StorageService;

/**
 * The demo cases exist only when {@code kommunfix.demo.cases} (KOMMUNFIX_DEMO_CASES) is true. Off,
 * which is the default, there is no such component: nothing is created.
 */
class DemoCasesFlagTest {

    private final CaseRepository repository = mock(CaseRepository.class);
    private final StorageService storage = mock(StorageService.class);

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withBean(CaseRepository.class, () -> repository)
                .withBean(MunicipalityService.class, () -> mock(MunicipalityService.class))
                .withBean(StorageService.class, () -> storage)
                .withBean(TransactionOperations.class, TransactionOperations::withoutTransaction)
                .withUserConfiguration(DemoCases.class);
    }

    @Test
    void withoutTheSettingNothingIsCreated() {
        runner().run(context -> assertThat(context).doesNotHaveBean(DemoCases.class));
        verifyNoInteractions(repository, storage);
    }

    @Test
    void setToFalseNothingIsCreated() {
        runner().withPropertyValues("kommunfix.demo.cases=false")
                .run(context -> assertThat(context).doesNotHaveBean(DemoCases.class));
        verifyNoInteractions(repository, storage);
    }

    @Test
    void setToTrueTheComponentExists() {
        runner().withPropertyValues("kommunfix.demo.cases=true")
                .run(context -> assertThat(context).hasSingleBean(DemoCases.class));
    }

    @Test
    void theDefaultInTheApplicationIsOff() throws Exception {
        java.util.Properties properties = new java.util.Properties();
        try (var in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(in);
        }
        assertThat(properties.getProperty("kommunfix.demo.cases"))
                .isEqualTo("${KOMMUNFIX_DEMO_CASES:false}");
    }
}
