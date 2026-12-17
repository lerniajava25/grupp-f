package se.kommunfix.cases;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.municipality.MunicipalityService;
import se.kommunfix.storage.StorageService;

/**
 * Cases for the demo of the staff page (docs/demo.md): only when {@code kommunfix.demo.cases}
 * (KOMMUNFIX_DEMO_CASES) is true; the default is false and then this component does not exist.
 *
 * <p>At startup, if no demo case exists yet, it creates four cases that need attention, one per
 * reason staff can meet, through the same domain methods the delivery uses (never SQL). The
 * reporters are made up ({@code demo-N@kommunfix.example}, the reserved test domain), and those
 * addresses are also how a later start sees that the cases exist: a restart creates nothing, also
 * after staff have sent a case again.
 */
@Component
@ConditionalOnProperty(name = "kommunfix.demo.cases", havingValue = "true")
class DemoCases implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoCases.class);
    private static final String REPORTER_EMAILS = "demo-%@kommunfix.example";

    private final CaseRepository repository;
    private final MunicipalityService municipalities;
    private final StorageService storage;
    private final TransactionOperations transactions;

    DemoCases(
            CaseRepository repository,
            MunicipalityService municipalities,
            StorageService storage,
            TransactionOperations transactions) {
        this.repository = repository;
        this.municipalities = municipalities;
        this.storage = storage;
        this.transactions = transactions;
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer created = transactions.execute(status -> createIfMissing());
        log.info("Demo cases: {} created", created);
    }

    private int createIfMissing() {
        if (repository.existsByReporterEmailLike(REPORTER_EMAILS)) {
            return 0;
        }
        UUID image = demoImage();

        // 1. The recipient's mail server refused the address: permanent after one attempt.
        Case rejected =
                submitted(
                        1,
                        "Potthål i körbanan på Storgatan",
                        "Ett djupt hål mitt i körfältet, ungefär 40 cm brett. Bilar väjer ut i"
                                + " mötande fält.",
                        Category.STREETS,
                        57.7066,
                        11.9668,
                        image,
                        true);
        failedAttempts(rejected, 1);
        needsAttention(rejected, FailureReason.RECIPIENT_REJECTED);

        // 2. Every automatic attempt failed.
        Case exhausted =
                submitted(
                        2,
                        "Trasig gatlykta vid Möllevångstorget",
                        "Lyktan närmast busshållplatsen har varit släckt i över en vecka.",
                        Category.STREET_LIGHTING,
                        55.5916,
                        13.0084,
                        image,
                        true);
        failedAttempts(exhausted, 5);
        needsAttention(exhausted, FailureReason.ATTEMPTS_EXHAUSTED);

        // 3. The image is not in storage (its key points at nothing).
        Case noImage =
                submitted(
                        3,
                        "Nedfallet träd över cykelbanan",
                        "En stor gren ligger tvärs över cykelbanan längs Fyrisån efter stormen.",
                        Category.TREES,
                        59.8586,
                        17.6389,
                        UUID.randomUUID(),
                        true);
        failedAttempts(noImage, 1);
        needsAttention(noImage, FailureReason.IMAGE_MISSING);

        // 4. No municipality, so no recipient: "Skicka igen" answers 409.
        Case nowhere =
                submitted(
                        4,
                        "Översvämmad gångväg vid hamnen",
                        "Vattnet står flera centimeter högt över gångvägen efter regnet.",
                        Category.WATER,
                        57.2000,
                        19.9000,
                        image,
                        false);
        needsAttention(nowhere, FailureReason.NO_MUNICIPALITY);
        return 4;
    }

    /** A verified, submitted case, as after the reporter's email code. */
    private Case submitted(
            int number,
            String title,
            String description,
            Category category,
            double latitude,
            double longitude,
            UUID imageKey,
            boolean withMunicipality) {
        Municipality municipality =
                withMunicipality
                        ? municipalities
                                .findAt(latitude, longitude)
                                .orElseThrow(() ->
                                        new IllegalStateException(
                                                "Demo case "
                                                        + number
                                                        + ": no municipality at its"
                                                        + " position"))
                        : null;
        Case reported =
                new Case(
                        title,
                        description,
                        category,
                        latitude,
                        longitude,
                        imageKey,
                        municipality,
                        new Reporter(
                                "Demo",
                                "Anmälare " + number,
                                "demo-" + number + "@kommunfix.example",
                                null,
                                null));
        // Nobody holds this key: like every anonymous case, it opens for staff endpoints only.
        reported.protectWithKeyHash(CaseKey.hash(CaseKey.generate()));
        reported.markReporterVerified();
        reported.submit();
        return reported;
    }

    private static void failedAttempts(Case reported, int attempts) {
        for (int attempt = 0; attempt < attempts; attempt++) {
            reported.startAttempt(Instant.now());
            reported.recordFailedDelivery();
        }
    }

    private void needsAttention(Case reported, FailureReason reason) {
        reported.noteFailure(reason);
        reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
        repository.save(reported);
    }

    /**
     * One drawn placeholder image for the cases that have one, so that "Skicka igen" can deliver
     * them. If storage cannot take it, the key points at nothing and such a case fails again as
     * "image missing": the demo still starts.
     */
    private UUID demoImage() {
        try {
            return UUID.fromString(storage.store(placeholderJpeg(), "image/jpeg").objectKey());
        } catch (RuntimeException | IOException e) {
            log.warn("Demo cases: no image stored ({})", e.getClass().getSimpleName());
            return UUID.randomUUID();
        }
    }

    private static byte[] placeholderJpeg() throws IOException {
        BufferedImage image = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(0x5B, 0x64, 0x60));
            graphics.fillRect(0, 0, 640, 480);
            graphics.setColor(new Color(0x2F, 0x35, 0x33));
            graphics.fillOval(220, 170, 200, 140);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpg", out)) {
            throw new IOException("No JPEG writer");
        }
        return out.toByteArray();
    }
}
