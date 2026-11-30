package se.kommunfix.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith;
import static com.tngtech.archunit.core.domain.properties.CanBeAnnotated.Predicates.annotatedWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Repository;

/**
 * Architecture rules for KommunFix. Applied to production code by {@link ArchitectureTest} and
 * proven to catch violations by {@link ArchitectureRulesTest}.
 */
public final class ArchitectureRules {

    /** The only package allowed to use Spring AI. */
    public static final String AI_PACKAGE = "se.kommunfix.ai..";

    private static final DescribedPredicate<JavaClass> REPOSITORIES =
            annotatedWith(Repository.class)
                    .or(assignableTo("org.springframework.data.repository.Repository"))
                    .or(simpleNameEndingWith("Repository"))
                    .as("repositories");

    /** Controllers go through services; they never touch repositories directly. */
    public static final ArchRule CONTROLLERS_MUST_NOT_ACCESS_REPOSITORIES =
            noClasses()
                    .that()
                    .areMetaAnnotatedWith(Controller.class)
                    .should()
                    .dependOnClassesThat(REPOSITORIES)
                    .as("Controllers must not access repositories directly")
                    .because("controllers must go through a service (see AGENTS.md)")
                    // No controllers means nothing to violate.
                    .allowEmptyShould(true);

    /** Spring AI is an implementation detail of the AI service. */
    public static final ArchRule ONLY_AI_PACKAGE_MAY_DEPEND_ON_SPRING_AI =
            noClasses()
                    .that()
                    .resideOutsideOfPackage(AI_PACKAGE)
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("org.springframework.ai..")
                    .as("Only se.kommunfix.ai may depend on Spring AI")
                    .because("the AI provider must stay replaceable behind the AI service")
                    // A code base with only se.kommunfix.ai classes has nothing to violate.
                    .allowEmptyShould(true);

    /**
     * No dependency cycles between the service packages directly below {@code rootPackage} (e.g.
     * se.kommunfix.cases, se.kommunfix.geo).
     */
    public static ArchRule noCyclesBetweenServicePackages(String rootPackage) {
        return slices().matching(rootPackage + ".(*)..")
                .namingSlices("service '$1'")
                .should()
                .beFreeOfCycles()
                .as("Service packages below " + rootPackage + " must be free of cycles");
    }

    private ArchitectureRules() {}
}
