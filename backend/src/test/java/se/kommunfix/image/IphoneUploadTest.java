package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.GpsDirectory;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.imaging.HeicConverter;
import se.kommunfix.imaging.HeicConverterUnavailableException;
import se.kommunfix.imaging.UnreadableImageException;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageProperties;
import se.kommunfix.storage.StorageService;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** What an iPhone sends to POST /api/images/analyze: HEIC, and the device's position. */
@ExtendWith(OutputCaptureExtension.class)
class IphoneUploadTest {

    /** Five minutes after the photo in jpeg-with-gps.jpg and iphone-like.heic was taken. */
    private static final Instant NOW = Instant.parse("2026-11-20T13:35:15Z");

    private final S3Client s3 = mock(S3Client.class);
    private final HeicConverter converter = mock(HeicConverter.class);
    private MockMvc mvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<CaseSuggestionService> noAi = mock(ObjectProvider.class);
        StorageService storage =
                new StorageService(
                        s3,
                        mock(S3Presigner.class),
                        new StorageProperties(
                                URI.create("http://localhost:3900"),
                                "garage",
                                "kommunfix-images",
                                "k",
                                "s",
                                true,
                                null));
        ImageAnalysisService service =
                new ImageAnalysisService(
                        new MetadataService(),
                        storage,
                        noAi,
                        converter,
                        new LocationResolver(Duration.ofMinutes(15)),
                        Clock.fixed(NOW, ZoneOffset.UTC));
        mvc =
                MockMvcBuilders.standaloneSetup(new ImageController(service))
                        .setControllerAdvice(new ImageProblemHandler())
                        .build();
    }

    private static byte[] heic() {
        return ImageAnalyzeControllerTest.fixture("/heic/iphone-like.heic");
    }

    private static byte[] jpeg() {
        return ImageAnalyzeControllerTest.fixture("/metadata/jpeg-without-exif.jpg");
    }

    /** A photo taken 2026-11-20 14:30:15 without GPS: the GPS tag is renamed to an unknown one. */
    private static byte[] jpegTakenNowWithoutGps() {
        byte[] jpeg = ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg");
        for (int i = 0; i < jpeg.length - 3; i++) {
            if ((jpeg[i] & 0xFF) == 0x88 && jpeg[i + 1] == 0x25 && jpeg[i + 2] == 0) {
                jpeg[i + 1] = 0x7F;
                return jpeg;
            }
        }
        throw new IllegalStateException("no GPS tag");
    }

    private ResultActions upload(byte[] bytes, String contentType, String... position)
            throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/images/analyze");
        request.file(new MockMultipartFile("file", "IMG_0001", contentType, bytes));
        for (int i = 0; i + 1 < position.length; i += 2) {
            request.param(position[i], position[i + 1]);
        }
        return mvc.perform(request);
    }

    private byte[] stored() throws Exception {
        ArgumentCaptor<RequestBody> body = ArgumentCaptor.captor();
        verify(s3).putObject(any(Consumer.class), body.capture());
        try (InputStream in = body.getValue().contentStreamProvider().newStream()) {
            return in.readAllBytes();
        }
    }

    // ---------------------------------------------------------------- HEIC

    @Test
    void aHeicIsStoredAsAStrippedJpegWithTheOriginalsMetadataInTheResponse() throws Exception {
        // EXIF with GPS and orientation 6, as heif-convert may copy it: pixels are already upright.
        when(converter.toJpeg(heic()))
                .thenReturn(ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg"));

        upload(heic(), "image/heic")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.latitude").value(closeTo(57.7066, 1e-5)))
                .andExpect(jsonPath("$.capturedAt").value("2026-11-20T14:30:15"))
                .andExpect(jsonPath("$.location.source").value("EXIF"));

        byte[] stored = stored();
        assertThat(Arrays.copyOf(stored, 3)).containsExactly(0xFF, 0xD8, 0xFF);
        assertThat(
                        ImageMetadataReader.readMetadata(new ByteArrayInputStream(stored))
                                .getFirstDirectoryOfType(GpsDirectory.class))
                .isNull();
    }

    @ParameterizedTest
    @CsvSource({"image/jpeg", "image/heif", "application/octet-stream"})
    void aHeicIsRecognisedByItsContentWhateverThePhoneCallsIt(String declared) throws Exception {
        when(converter.toJpeg(any())).thenReturn(jpeg());
        upload(heic(), declared).andExpect(status().isOk());
        verify(converter).toJpeg(heic());
    }

    @Test
    void aJpegThatThePhoneStillCallsHeicIsAccepted() throws Exception {
        upload(jpeg(), "image/heic").andExpect(status().isOk());
        verifyNoInteractions(converter);
    }

    @Test
    void withoutAConverterItIs503AndNothingIsStored() throws Exception {
        when(converter.toJpeg(any()))
                .thenThrow(new HeicConverterUnavailableException("not installed"));
        upload(heic(), "image/heic")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("HEIC kan inte konverteras just nu"))
                .andExpect(content().string(not(containsString("not installed"))));
        verifyNoInteractions(s3);
    }

    @Test
    void aBrokenHeicIs400() throws Exception {
        when(converter.toJpeg(any())).thenThrow(new UnreadableImageException("exit code 1"));
        upload(heic(), "image/heic")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("UNREADABLE"));
        upload("not an image".getBytes(java.nio.charset.StandardCharsets.UTF_8), "image/heic")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("UNREADABLE"));
        verifyNoInteractions(s3);
    }

    @Test
    void aTooLargeHeicIs413AndIsNotConverted() throws Exception {
        upload(Arrays.copyOf(heic(), 10 * 1024 * 1024 + 1), "image/heic")
                .andExpect(status().isContentTooLarge());
        verifyNoInteractions(converter, s3);
    }

    // ---------------------------------------------------------------- position

    @Test
    void aNewPhotoWithoutGpsGetsTheDevicePosition() throws Exception {
        upload(
                        jpegTakenNowWithoutGps(),
                        "image/jpeg",
                        "latitude",
                        "59.3293",
                        "longitude",
                        "18.0686",
                        "accuracyMeters",
                        "12.5")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location.source").value("DEVICE"))
                .andExpect(jsonPath("$.location.latitude").value(59.3293))
                .andExpect(jsonPath("$.location.longitude").value(18.0686))
                .andExpect(jsonPath("$.location.accuracyMeters").value(12.5))
                // These two stay what they were: the position in the image.
                .andExpect(jsonPath("$.latitude").value(nullValue()))
                .andExpect(jsonPath("$.longitude").value(nullValue()));
    }

    @Test
    void aPhotoWithoutCaptureTimeGetsNoPosition() throws Exception {
        upload(jpeg(), "image/jpeg", "latitude", "59.3293", "longitude", "18.0686")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location.source").value("NONE"))
                .andExpect(jsonPath("$.location.latitude").value(nullValue()))
                .andExpect(jsonPath("$.location.longitude").value(nullValue()))
                .andExpect(jsonPath("$.location.accuracyMeters").value(nullValue()));
    }

    @Test
    void accuracyIsOptionalAndEmptyFieldsCountAsMissing() throws Exception {
        upload(jpegTakenNowWithoutGps(), "image/jpeg", "latitude", "-90", "longitude", "180")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location.source").value("DEVICE"));
        upload(
                        jpegTakenNowWithoutGps(),
                        "image/jpeg",
                        "latitude",
                        "",
                        "longitude",
                        " ",
                        "accuracyMeters",
                        "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location.source").value("NONE"));
    }

    @ParameterizedTest
    @CsvSource({
        "90.01, 20.263035, 5",
        "-90.01, 20.263035, 5",
        "63.825847, 180.01, 5",
        "63.825847, -180.01, 5",
        "63.825847, 20.263035, -1",
        "NaN, 20.263035, 5",
        "63.825847, Infinity, 5",
        "63.825847, 20.263035, NaN",
        "abc777, 20.263035, 5",
        "63.825847, , 5",
        ", 20.263035, 5",
        ", , 5",
    })
    void anInvalidPositionIs400AndNothingIsStoredOrLogged(
            String latitude, String longitude, String accuracy, CapturedOutput output)
            throws Exception {
        upload(
                        jpeg(),
                        "image/jpeg",
                        "latitude",
                        latitude == null ? "" : latitude,
                        "longitude",
                        longitude == null ? "" : longitude,
                        "accuracyMeters",
                        accuracy)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Ogiltig position"))
                .andExpect(content().string(not(containsString("abc777"))));
        verifyNoInteractions(s3);
        assertThat(output)
                .doesNotContain("63.825847")
                .doesNotContain("20.263035")
                .doesNotContain("abc777");
    }
}
