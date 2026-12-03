package se.kommunfix.storage;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Object storage settings ({@code kommunfix.storage.*}), filled from environment variables (see
 * application.properties and .env.example). No secrets in code.
 */
@ConfigurationProperties("kommunfix.storage")
public record StorageProperties(
        URI endpoint,
        String region,
        String bucket,
        String accessKeyId,
        String secretAccessKey,
        boolean pathStyleAccess,
        Duration presignedUrlTtl) {

    /** Presigned URLs are short-lived unless configured otherwise. */
    public static final Duration DEFAULT_PRESIGNED_URL_TTL = Duration.ofMinutes(5);

    public StorageProperties {
        if (presignedUrlTtl == null) {
            presignedUrlTtl = DEFAULT_PRESIGNED_URL_TTL;
        }
    }

    /** Never prints the secret key (records include every field by default). */
    @Override
    public String toString() {
        return "StorageProperties[endpoint="
                + endpoint
                + ", region="
                + region
                + ", bucket="
                + bucket
                + ", accessKeyId="
                + accessKeyId
                + ", secretAccessKey=****, pathStyleAccess="
                + pathStyleAccess
                + ", presignedUrlTtl="
                + presignedUrlTtl
                + "]";
    }
}
