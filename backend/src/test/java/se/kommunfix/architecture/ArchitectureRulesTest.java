package se.kommunfix.architecture;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

/**
 * Proves that each architecture rule actually detects violations, using deliberately broken fixture
 * classes under {@code archfixture} (test sources only).
 */
class ArchitectureRulesTest {

    private static final String FIXTURES = "archfixture";

    private static JavaClasses importPackage(String... packages) {
        return new ClassFileImporter().importPackages(packages);
    }

    @Test
    void controllerUsingRepositoryIsRejected() {
        JavaClasses classes = importPackage(FIXTURES + ".layering.bad");

        assertThatThrownBy(() ->
                        ArchitectureRules.CONTROLLERS_MUST_NOT_ACCESS_REPOSITORIES.check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("ReportController")
                .hasMessageContaining("ReportRepository");
    }

    @Test
    void controllerUsingServiceIsAllowed() {
        JavaClasses classes = importPackage(FIXTURES + ".layering.good");

        assertThatCode(() ->
                        ArchitectureRules.CONTROLLERS_MUST_NOT_ACCESS_REPOSITORIES.check(classes))
                .doesNotThrowAnyException();
    }

    @Test
    void springAiOutsideAiPackageIsRejected() {
        JavaClasses classes = importPackage(FIXTURES + ".springai");

        assertThatThrownBy(() ->
                        ArchitectureRules.ONLY_AI_PACKAGE_MAY_DEPEND_ON_SPRING_AI.check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("CaseServiceUsingSpringAi");
    }

    @Test
    void springAiInsideAiPackageIsAllowed() {
        JavaClasses classes = importPackage("se.kommunfix.ai.archfixture");

        assertThatCode(() ->
                        ArchitectureRules.ONLY_AI_PACKAGE_MAY_DEPEND_ON_SPRING_AI.check(classes))
                .doesNotThrowAnyException();
    }

    @Test
    void cycleBetweenServicePackagesIsRejected() {
        String root = FIXTURES + ".cycle";
        JavaClasses classes = importPackage(root);

        assertThatThrownBy(
                        () -> ArchitectureRules.noCyclesBetweenServicePackages(root).check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Cycle");
    }

    @Test
    void oneWayDependencyBetweenServicePackagesIsAllowed() {
        String root = FIXTURES + ".acyclic";
        JavaClasses classes = importPackage(root);

        assertThatCode(() -> ArchitectureRules.noCyclesBetweenServicePackages(root).check(classes))
                .doesNotThrowAnyException();
    }
}
