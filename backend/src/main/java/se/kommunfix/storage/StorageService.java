package se.kommunfix.storage;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.UUID;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

/**
 * Stores citizen images privately in Garage (S3 API). Objects are never public: they are read
 * through short-lived presigned URLs only.
 */
public class StorageService {

    private final S3Client s3;
    private final S3Presigner presigner;
    private final StorageProperties properties;
    private final ImageValidator validator = new ImageValidator();

    public StorageService(S3Client s3, S3Presigner presigner, StorageProperties properties) {
        this.s3 = s3;
        this.presigner = presigner;
        this.properties = properties;
    }

    /**
     * Validates and stores an image under a random UUID key.
     *
     * <p>The client's filename is deliberately not taken and never stored: it can contain personal
     * data (GDPR). Objects are identified only by their UUID key.
     *
     * @param contentType the declared MIME type; must match the detected format
     * @throws InvalidImageException if the file is empty, larger than 10 MB, not JPEG/PNG/WebP
     *     (HEIC is rejected) by its signature, or its content does not match the declared type
     */
    public StoredImage store(byte[] bytes, String contentType) {
        ImageType type = validator.validate(bytes, contentType);
        String objectKey = UUID.randomUUID().toString();
        s3.putObject(
                request ->
                        request.bucket(properties.bucket())
                                .key(objectKey)
                                .contentType(type.contentType())
                                .contentLength((long) bytes.length),
                RequestBody.fromBytes(bytes));
        return new StoredImage(objectKey, properties.bucket(), type.contentType(), bytes.length);
    }

    /** A short-lived (default 5 min) GET URL for one object. */
    public URI presignedUrl(String objectKey) {
        String key = requireObjectKey(objectKey);
        PresignedGetObjectRequest presigned =
                presigner.presignGetObject(request ->
                        request.signatureDuration(properties.presignedUrlTtl())
                                .getObjectRequest(get -> get.bucket(properties.bucket()).key(key)));
        try {
            return presigned.url().toURI();
        } catch (URISyntaxException e) {
            throw new IllegalStateException("The S3 SDK returned an invalid presigned URL", e);
        }
    }

    /** Deletes one object (idempotent). */
    public void delete(String objectKey) {
        String key = requireObjectKey(objectKey);
        s3.deleteObject(request -> request.bucket(properties.bucket()).key(key));
    }

    /** Only keys this service created (canonical lower-case UUIDs) are accepted. */
    private static String requireObjectKey(String objectKey) {
        if (objectKey != null) {
            try {
                if (UUID.fromString(objectKey).toString().equals(objectKey)) {
                    return objectKey;
                }
            } catch (IllegalArgumentException ignored) {
                // fall through to the clear error below
            }
        }
        throw new IllegalArgumentException("objectKey must be a UUID created by StorageService");
    }
}
