package se.kommunfix.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI wiring. Until a real provider is added (Spring AI, later PR), {@link FakeImageAnalyzer} is
 * used; a provider-backed {@link ImageAnalyzer} bean replaces it.
 */
@Configuration(proxyBeanMethods = false)
class AiConfiguration {

    @Bean
    @ConditionalOnMissingBean(ImageAnalyzer.class)
    ImageAnalyzer fakeImageAnalyzer() {
        return new FakeImageAnalyzer();
    }

    @Bean
    MetadataStripper metadataStripper() {
        return new MetadataStripper();
    }

    @Bean
    CaseSuggestionService caseSuggestionService(ImageAnalyzer analyzer, MetadataStripper stripper) {
        return new CaseSuggestionService(analyzer, stripper);
    }
}
