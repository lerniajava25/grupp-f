package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FakeImageAnalyzerTest {

    @Test
    void isDeterministicAndClearlyNotARealAnalysis() {
        FakeImageAnalyzer fake = new FakeImageAnalyzer();
        CaseSuggestion first = fake.analyze(new byte[] {1, 2, 3}, "image/jpeg").orElseThrow();
        CaseSuggestion second = fake.analyze(new byte[] {9, 9}, "image/png").orElseThrow();

        assertThat(first).isEqualTo(second);
        assertThat(first.category()).isEqualTo(Category.OTHER);
        assertThat(first.isIssue()).isTrue();
        assertThat(first.description()).containsIgnoringCase("ingen AI");
        assertThat(first.title()).hasSizeLessThanOrEqualTo(SuggestionParser.MAX_TITLE);
    }
}
