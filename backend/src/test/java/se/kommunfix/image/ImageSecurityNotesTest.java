package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * GET /api/images/{objectKey} is open until login exists. Moved unchanged from
 * ImageViewDocumentationTest, which tested the Swagger document and was removed with Swagger.
 */
class ImageSecurityNotesTest {

    @Test
    void theSecurityNotesSayTheEndpointMustBeProtectedWhenLoginArrives() throws Exception {
        java.nio.file.Path fromBackend = java.nio.file.Path.of("../docs/security.md");
        java.nio.file.Path notes =
                java.nio.file.Files.exists(fromBackend)
                        ? fromBackend
                        : java.nio.file.Path.of("docs/security.md");

        assertThat(java.nio.file.Files.readString(notes))
                .contains("GET /api/images/{objectKey}")
                .containsIgnoringCase("must be protected");
    }
}
