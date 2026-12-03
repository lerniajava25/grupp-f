package se.kommunfix.storage;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Builds the S3 client and presigner for Garage from {@link StorageProperties}. */
public final class StorageClients {

    private StorageClients() {}

    /**
     * Credentials are read when a request is signed, not at startup, so the application starts
     * without S3 keys; using storage without them fails with a clear message.
     */
    public static AwsCredentialsProvider credentialsProvider(StorageProperties properties) {
        return () -> {
            if (isBlank(properties.accessKeyId()) || isBlank(properties.secretAccessKey())) {
                throw new IllegalStateException(
                        "S3 credentials are not configured: set S3_ACCESS_KEY_ID and"
                                + " S3_SECRET_ACCESS_KEY (see .env.example and infra/garage/README.md).");
            }
            return AwsBasicCredentials.create(
                    properties.accessKeyId(), properties.secretAccessKey());
        };
    }

    public static S3Client s3Client(StorageProperties properties) {
        return S3Client.builder()
                .endpointOverride(properties.endpoint())
                .region(Region.of(properties.region()))
                .credentialsProvider(credentialsProvider(properties))
                .forcePathStyle(properties.pathStyleAccess())
                // Garage does not need the SDK's default extra checksums; only send them if
                // required.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .build();
    }

    public static S3Presigner presigner(StorageProperties properties) {
        return S3Presigner.builder()
                .endpointOverride(properties.endpoint())
                .region(Region.of(properties.region()))
                .credentialsProvider(credentialsProvider(properties))
                .serviceConfiguration(
                        S3Configuration.builder()
                                .pathStyleAccessEnabled(properties.pathStyleAccess())
                                .build())
                .build();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
