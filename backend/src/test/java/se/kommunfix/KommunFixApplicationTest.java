package se.kommunfix;

import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Test;

/** Smoke test: the application boots through its real entry point. */
class KommunFixApplicationTest {

    @Test
    void mainStartsTheApplication() {
        assertThatCode(() ->
                        KommunFixApplication.main(
                                new String[] {
                                    "--spring.main.web-application-type=none",
                                    "--spring.main.banner-mode=off"
                                }))
                .doesNotThrowAnyException();
    }
}
