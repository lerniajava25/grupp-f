package se.kommunfix.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.SmartInitializingSingleton;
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

    private static final Logger LOG = LoggerFactory.getLogger(AiConfiguration.class);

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
                geminiChatModel,
                stripper,
                properties.geminiModel(),
                properties.timeout(),
                GeminiRetry.of(properties));
    }

    @Bean
    MetadataStripper metadataStripper() {
        return new MetadataStripper();
    }

    @Bean
    AiImageConverter aiImageConverter(MetadataStripper stripper) {
        return new AiImageConverter(stripper);
    }

    @Bean
    CaseSuggestionService caseSuggestionService(
            ImageAnalyzer analyzer, AiImageConverter aiImageConverter) {
        return new CaseSuggestionService(analyzer, aiImageConverter);
    }

    /** Logs once at startup which analyzer is active. Never logs the key. */
    @Bean
    SmartInitializingSingleton aiStartupLog(ImageAnalyzer analyzer, AiProperties properties) {
        return () -> {
            LOG.info(describe(analyzer, properties));
            LOG.info(describeImageSupport());
        };
    }

    static String describeImageSupport() {
        return "AI image copy: decodes JPEG, PNG, WebP (HEIC is converted to JPEG first); made from the"
                + " stored JPEG (max "
                + se.kommunfix.imaging.JpegNormalizer.STORED_MAX_SIDE
                + " px), sent at max "
                + AiImageConverter.MAX_SIDE
                + " px";
    }

    static String describe(ImageAnalyzer analyzer, AiProperties properties) {
        if (analyzer instanceof GeminiImageAnalyzer gemini) {
            GeminiRetry retry = gemini.retry();
            String fallback = retry.fallbackFor(gemini.model());
            return "AI analysis: Gemini (model "
                    + properties.geminiModel()
                    + ", timeout "
                    + properties.timeout().toSeconds()
                    + " s, "
                    + retry.maxRetries()
                    + " retries on 503/429/timeout, fallback "
                    + (fallback == null ? "none" : fallback)
                    + "). GOOGLE_API_KEY is set; images are sent to Google without metadata.";
        }
        if (analyzer instanceof FakeImageAnalyzer) {
            return "AI analysis: FAKE analyzer (GOOGLE_API_KEY is not set). Every image gets the same"
                    + " placeholder suggestion and nothing is sent to Google.";
        }
        return "AI analysis: custom analyzer " + analyzer.getClass().getName();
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
