package se.kommunfix.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsCredentials;

class StorageClientsTest {

    private static StorageProperties properties(String accessKeyId, String secret) {
        return new StorageProperties(
                URI.create("http://localhost:3900"),
                "garage",
                "kommunfix-images",
                accessKeyId,
                secret,
                true,
                Duration.ofMinutes(5));
    }

    @Test
    void toStringNeverContainsTheSecretKey() {
        String text = properties("GKexample", "super-secret-value").toString();
        assertThat(text).doesNotContain("super-secret-value").contains("GKexample");
    }

    @Test
    void missingCredentialsFailWithAClearMessageWhenTheyAreUsed() {
        var provider = StorageClients.credentialsProvider(properties("", null));
        assertThatThrownBy(provider::resolveCredentials)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("S3_ACCESS_KEY_ID")
                .hasMessageContaining("S3_SECRET_ACCESS_KEY");
    }

    @Test
    void configuredCredentialsAreUsed() {
        AwsCredentials credentials =
                StorageClients.credentialsProvider(properties("GKexample", "secret"))
                        .resolveCredentials();
        assertThat(credentials.accessKeyId()).isEqualTo("GKexample");
        assertThat(credentials.secretAccessKey()).isEqualTo("secret");
    }

    @Test
    void clientsCanBeBuiltWithoutCredentials() {
        // The app (and tests that start the Spring context) must start without S3 keys.
        try (var s3 = StorageClients.s3Client(properties("", ""));
                var presigner = StorageClients.presigner(properties("", ""))) {
            assertThat(s3).isNotNull();
            assertThat(presigner).isNotNull();
        }
    }
}
