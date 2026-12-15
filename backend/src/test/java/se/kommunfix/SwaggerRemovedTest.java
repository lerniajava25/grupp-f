package se.kommunfix;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.ClassUtils;

/**
 * Swagger UI and the OpenAPI document are gone (docs/security.md): they described every endpoint to
 * anyone on the internet behind the tunnel. The API is documented in docs/api-*.md.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SwaggerRemovedTest {

    @Autowired private MockMvc mvc;

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/swagger-ui.html",
                "/swagger-ui/index.html",
                "/v3/api-docs",
                "/v3/api-docs.yaml"
            })
    void isNotServed(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test
    void springdocIsNotOnTheClasspath() {
        assertThat(
                        ClassUtils.isPresent(
                                "org.springdoc.core.configuration.SpringDocConfiguration", null))
                .isFalse();
    }

    /** Spring AI brings the swagger annotations itself; our own code must not use them. */
    @Test
    void ourCodeHasNoSwaggerAnnotations() {
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAPackage("io.swagger..")
                .check(
                        new ClassFileImporter()
                                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                                .importPackages("se.kommunfix"));
    }
}
