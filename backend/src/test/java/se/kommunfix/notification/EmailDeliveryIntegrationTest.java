package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import se.kommunfix.cases.CaseDeliveryService;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredObject;
import tools.jackson.databind.JsonNode;

/**
 * The whole way of a case into the test mailbox: create it, confirm the reporter's code from the
 * code mail in MailDev and so submit it over real HTTP (real PostGIS test database, real
 * municipality borders), deliver it with the real email sender and the real SMTP client, and read
 * the mail back from a real MailDev (the image of docker-compose.yml).
 *
 * <p>Storage is a mock that returns a fixed JPEG: reading from Garage is tested in
 * ImageViewIntegrationTest, building the attachment from a stored object in EmailCaseSenderTest.
 * Other test classes share the database; their leftover due cases may be delivered here too, so the
 * test looks only for the mail of its own case.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "kommunfix.notification.sender=email")
@AutoConfigureRestTestClient
@Testcontainers
// Its context (email sender, mocked storage) is used by no other class. Closing it afterwards gives
// its 10 database connections back: every cached context keeps a pool on the one shared test
// database, and PostgreSQL allows 100 connections in all.
@DirtiesContext
class EmailDeliveryIntegrationTest {

    @Container static final MailDevContainer MAILDEV = new MailDevContainer();

    @DynamicPropertySource
    static void mailbox(DynamicPropertyRegistry registry) {
        registry.add("kommunfix.notification.email.host", MAILDEV::smtpHost);
        registry.add("kommunfix.notification.email.port", MAILDEV::smtpPort);
    }

    /** About 300 KB: the attachment needs many writes, as a real photo does. */
    private static final byte[] JPEG = jpeg(300_000);

    @MockitoBean private StorageService storage;
    @Autowired private RestTestClient http;
    @Autowired private CaseDeliveryService delivery;
    @Autowired private ApplicationContext context;

    private static byte[] jpeg(int size) {
        // A fixed, varied pattern (not compressible to nothing), the same on every run.
        byte[] bytes = new byte[size];
        for (int i = 0; i < size; i++) {
            bytes[i] = (byte) (i * 31 + (i >> 8) * 17);
        }
        bytes[0] = (byte) 0xFF;
        bytes[1] = (byte) 0xD8;
        bytes[2] = (byte) 0xFF;
        return bytes;
    }

    @BeforeEach
    void storageHasAJpegForEveryKey() {
        when(storage.open(anyString()))
                .thenAnswer(call ->
                        Optional.of(new StoredObject(new ByteArrayInputStream(JPEG), JPEG.length)));
    }

    /** The code in the newest code mail to {@code address} in MailDev. */
    private String codeMailedTo(String address) {
        String code = null;
        for (JsonNode mail : MAILDEV.emails()) {
            if (mail.get("to").get(0).get("address").asString().equals(address)) {
                assertThat(mail.get("subject").asString()).isEqualTo("Din kod till KommunFix");
                Matcher digits =
                        Pattern.compile("Din kod till KommunFix är: ([0-9]{6})")
                                .matcher(mail.get("text").asString());
                assertThat(digits.find()).isTrue();
                code = digits.group(1);
            }
        }
        assertThat(code).as("a code mail to the reporter").isNotNull();
        return code;
    }

    /**
     * Creates a case by a guest reporter and submits it the way the app does: request a code, read
     * it from the code mail in MailDev, confirm it (which submits the case).
     */
    private UUID createAndSubmitACaseInGoteborg(String title) {
        String reporterEmail = "anna." + UUID.randomUUID() + "@example.se";
        EntityExchangeResult<JsonNode> created =
                http.post()
                        .uri("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(
                                """
                                {"title": "%s", "category": "Gatubelysning",
                                 "description": "Lyktan utanför Storgatan 1 lyser inte.",
                                 "latitude": 57.7066, "longitude": 11.9668,
                                 "imageKey": "%s",
                                 "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                              "email": "%s", "phone": "070-123 45 67"}}
                                """
                                        .formatted(title, UUID.randomUUID(), reporterEmail))
                        .exchange()
                        .returnResult(JsonNode.class);
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        UUID id = UUID.fromString(created.getResponseBody().get("id").asString());
        assertThat(
                        http.post()
                                .uri("/api/cases/{id}/verification", id)
                                .exchange()
                                .returnResult(JsonNode.class)
                                .getStatus())
                .isEqualTo(HttpStatus.ACCEPTED);
        EntityExchangeResult<JsonNode> confirmed =
                http.post()
                        .uri("/api/cases/{id}/verification/confirm", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\": \"" + codeMailedTo(reporterEmail) + "\"}")
                        .exchange()
                        .returnResult(JsonNode.class);
        assertThat(confirmed.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(confirmed.getResponseBody().get("status").asString()).isEqualTo("SUBMITTED");
        return id;
    }

    private String status(UUID id) {
        return http.get()
                .uri("/api/cases/{id}", id)
                .exchange()
                .returnResult(JsonNode.class)
                .getResponseBody()
                .get("status")
                .asString();
    }

    private void deliverUntilNothingIsDue() {
        for (int run = 0; run < 1000 && delivery.deliverDueCases() > 0; run++) {
            // Leftover due cases of other test classes may come first.
        }
    }

    private List<JsonNode> mailsFor(UUID caseId) {
        List<JsonNode> mails = new ArrayList<>();
        for (JsonNode mail : MAILDEV.emails()) {
            if (mail.get("messageId").asString().equals("case-" + caseId + "@kommunfix.example")) {
                mails.add(mail);
            }
        }
        return mails;
    }

    @Test
    void aSubmittedCaseArrivesInTheTestMailboxOnceWithItsImage() {
        UUID id = createAndSubmitACaseInGoteborg("Trasig gatlykta");

        deliverUntilNothingIsDue();

        assertThat(status(id)).isEqualTo("SENT");
        List<JsonNode> mails = mailsFor(id);
        assertThat(mails).hasSize(1);
        JsonNode mail = mails.get(0);
        assertThat(mail.get("to").get(0).get("address").asString())
                .isEqualTo("kommun-1480@kommunfix.example");
        assertThat(mail.get("from").get(0).get("address").asString())
                .isEqualTo("noreply@kommunfix.example");
        assertThat(mail.get("subject").asString()).isEqualTo("KommunFix-ärende: Trasig gatlykta");
        assertThat(mail.get("headers").get("auto-submitted").asString())
                .isEqualTo("auto-generated");
        assertThat(mail.get("text").asString())
                .contains("Kommun: Göteborg")
                .contains("Kategori: Gatubelysning")
                .contains("Lyktan utanför Storgatan 1 lyser inte.")
                .contains("https://www.openstreetmap.org/?mlat=57.706600&mlon=11.966800")
                .contains("Ärende-id: " + id)
                .contains("Anmälare:\nNamn: Anna Andersson\nE-post: anna.")
                .contains("Telefon: 070-123 45 67");
        assertThat(mail.has("html") && !mail.get("html").isNull()).isFalse();

        JsonNode attachments = mail.get("attachments");
        assertThat(attachments).hasSize(1);
        JsonNode attachment = attachments.get(0);
        assertThat(attachment.get("fileName").asString()).isEqualTo("arende-" + id + ".jpg");
        assertThat(attachment.get("contentType").asString()).isEqualTo("image/jpeg");
        assertThat(
                        MAILDEV.attachment(
                                mail.get("id").asString(),
                                attachment.get("generatedFileName").asString()))
                .isEqualTo(JPEG);
    }

    @Test
    void theEmailSenderIsUsedAndThereIsNoMailSenderBeanForAHealthCheck() {
        assertThat(context.getBean(se.kommunfix.notification.CaseSender.class))
                .isInstanceOf(EmailCaseSender.class);
        assertThat(context.getBeansOfType(JavaMailSender.class)).isEmpty();
    }
}
