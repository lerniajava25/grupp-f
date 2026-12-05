package se.kommunfix.ai;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * AI wiring. With a GOOGLE_API_KEY ({@code kommunfix.ai.google-api-key}) images are analysed by
 * Gemini ({@link GeminiImageAnalyzer}); without one, {@link FakeImageAnalyzer} is used and no
 * Gemini client is created.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiProperties.class)
class AiConfiguration {

    static final String API_KEY_PROPERTY = "kommunfix.ai.google-api-key";

    @Bean
    @Conditional(NoGoogleApiKey.class)
    @ConditionalOnMissingBean(ImageAnalyzer.class)
    ImageAnalyzer fakeImageAnalyzer() {
        return new FakeImageAnalyzer();
    }

    @Bean
    @Conditional(GoogleApiKey.class)
    ChatModel geminiChatModel(AiProperties properties) {
        return GeminiClients.chatModel(properties);
    }

    @Bean
    @Conditional(GoogleApiKey.class)
    @ConditionalOnMissingBean(ImageAnalyzer.class)
    ImageAnalyzer geminiImageAnalyzer(
            ChatModel geminiChatModel, MetadataStripper stripper, AiProperties properties) {
        return new GeminiImageAnalyzer(
                geminiChatModel, stripper, properties.geminiModel(), properties.timeout());
    }

    @Bean
    MetadataStripper metadataStripper() {
        return new MetadataStripper();
    }

    @Bean
    CaseSuggestionService caseSuggestionService(ImageAnalyzer analyzer, MetadataStripper stripper) {
        return new CaseSuggestionService(analyzer, stripper);
    }

    /** A non-blank GOOGLE_API_KEY is configured. */
    static final class GoogleApiKey implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return StringUtils.hasText(context.getEnvironment().getProperty(API_KEY_PROPERTY));
        }
    }

    /** No (or a blank) GOOGLE_API_KEY. */
    static final class NoGoogleApiKey implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return !StringUtils.hasText(context.getEnvironment().getProperty(API_KEY_PROPERTY));
        }
    }
}
