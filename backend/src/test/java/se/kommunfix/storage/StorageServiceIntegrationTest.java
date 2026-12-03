package se.kommunfix.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** StorageService against a real Garage node (same image and config as docker-compose.yml). */
@Testcontainers
class StorageServiceIntegrationTest {

    @Container static final GarageContainer GARAGE = new GarageContainer();

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static StorageProperties properties;
    private static S3Client s3;
    private static S3Presigner presigner;
    private static StorageService service;

    @BeforeAll
    static void connect() {
        properties = GARAGE.storageProperties(Duration.ofMinutes(5));
        s3 = StorageClients.s3Client(properties);
        presigner = StorageClients.presigner(properties);
        service = new StorageService(s3, presigner, properties);
    }

    @AfterAll
    static void close() {
        s3.close();
        presigner.close();
    }

    @Test
    void storesTheImageUnderARandomUuidKeyWithTheDetectedContentType() {
        byte[] png = ImageValidatorTest.png();

        StoredImage stored = service.store(png, "anna-andersson-gatan-12.png", "image/png");

        assertThat(UUID.fromString(stored.objectKey()).toString()).isEqualTo(stored.objectKey());
        assertThat(stored.objectKey()).doesNotContain("anna").doesNotContain(".png");
        assertThat(stored.bucket()).isEqualTo(GarageContainer.BUCKET);
        assertThat(stored.contentType()).isEqualTo("image/png");
        assertThat(stored.size()).isEqualTo(png.length);

        ResponseBytes<GetObjectResponse> object =
                s3.getObjectAsBytes(b -> b.bucket(GarageContainer.BUCKET).key(stored.objectKey()));
        assertThat(object.asByteArray()).isEqualTo(png);
        assertThat(object.response().contentType()).isEqualTo("image/png");
    }

    @Test
    void theSameFileStoredTwiceGetsTwoDifferentKeys() {
        StoredImage first = service.store(ImageValidatorTest.jpeg(), "x.jpg", "image/jpeg");
        StoredImage second = service.store(ImageValidatorTest.jpeg(), "x.jpg", "image/jpeg");
        assertThat(first.objectKey()).isNotEqualTo(second.objectKey());
    }

    @Test
    void presignedUrlGivesShortLivedReadAccess() throws Exception {
        byte[] webp = ImageValidatorTest.webp();
        StoredImage stored = service.store(webp, "photo.webp", "image/webp");

        URI url = service.presignedUrl(stored.objectKey());

        assertThat(url.getQuery()).contains("X-Amz-Expires=300");
        HttpResponse<byte[]> response = get(url);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(webp);
    }

    @Test
    void objectsAreNeverPublic() throws Exception {
        StoredImage stored = service.store(ImageValidatorTest.png(), "p.png", "image/png");
        URI unsigned =
                URI.create(
                        properties.endpoint()
                                + "/"
                                + GarageContainer.BUCKET
                                + "/"
                                + stored.objectKey());

        assertThat(get(unsigned).statusCode()).isEqualTo(403);
    }

    @Test
    void deleteRemovesTheObject() throws Exception {
        StoredImage stored = service.store(ImageValidatorTest.heic(), "h.heic", "image/heic");
        URI url = service.presignedUrl(stored.objectKey());

        service.delete(stored.objectKey());

        assertThat(get(url).statusCode()).isEqualTo(404);
        assertThatThrownBy(() ->
                        s3.headObject(
                                b -> b.bucket(GarageContainer.BUCKET).key(stored.objectKey())))
                .isInstanceOf(NoSuchKeyException.class);
    }

    @Test
    void invalidImagesAreNeverUploaded() {
        int before = objectCount();

        assertThatThrownBy(() ->
                        service.store(
                                "<html>".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                "x.png",
                                "image/png"))
                .isInstanceOf(InvalidImageException.class);
        assertThatThrownBy(() -> service.store(ImageValidatorTest.png(), "x.jpg", "image/jpeg"))
                .isInstanceOf(InvalidImageException.class);

        assertThat(objectCount()).isEqualTo(before);
    }

    @Test
    void onlyUuidObjectKeysAreAccepted() {
        for (String key :
                new String[] {
                    "../etc/passwd", "photo.png", "", "A1B2C3D4-0000-0000-0000-000000000000"
                }) {
            assertThatThrownBy(() -> service.presignedUrl(key))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.delete(key))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> service.presignedUrl(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static int objectCount() {
        return s3.listObjectsV2(b -> b.bucket(GarageContainer.BUCKET)).keyCount();
    }

    private static HttpResponse<byte[]> get(URI url) throws IOException, InterruptedException {
        return HTTP.send(
                HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }
}
