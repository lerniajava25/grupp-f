package se.kommunfix.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Applies the architecture rules to the production code. */
class ArchitectureTest {

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importProductionClasses() {
        productionClasses =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("se.kommunfix");
    }

    @Test
    void controllersMustNotAccessRepositories() {
        ArchitectureRules.CONTROLLERS_MUST_NOT_ACCESS_REPOSITORIES.check(productionClasses);
    }

    @Test
    void onlyAiPackageMayDependOnSpringAi() {
        ArchitectureRules.ONLY_AI_PACKAGE_MAY_DEPEND_ON_SPRING_AI.check(productionClasses);
    }

    @Test
    void noCyclesBetweenServicePackages() {
        ArchitectureRules.noCyclesBetweenServicePackages("se.kommunfix").check(productionClasses);
    }
}
