package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredObject;

/**
 * The email sender against a tiny SMTP server in this test, through the real mail sender that
 * {@link NotificationConfiguration} builds: real SMTP replies (550, 451), a server that never
 * answers (the read timeout must end the attempt), and what actually goes over the wire.
 */
class EmailCaseSenderSmtpStubTest {

    private static final UUID IMAGE_KEY = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};

    /** A one-connection-at-a-time SMTP server; {@code rcptReply} answers RCPT TO. */
    static final class SmtpStub implements AutoCloseable {
        final ServerSocket server;
        final CopyOnWriteArrayList<String> data = new CopyOnWriteArrayList<>();
        private final Thread thread;

        SmtpStub(String rcptReply, boolean silent) throws IOException {
            server = new ServerSocket(0);
            thread = Thread.ofVirtual().start(() -> serve(rcptReply, silent));
        }

        int port() {
            return server.getLocalPort();
        }

        private void serve(String rcptReply, boolean silent) {
            while (!server.isClosed()) {
                try (Socket client = server.accept()) {
                    if (silent) {
                        // Accepts the connection, then never says a word.
                        client.getInputStream().read();
                        continue;
                    }
                    talk(client, rcptReply);
                } catch (IOException e) {
                    // Closed by the test, or the client hung up.
                }
            }
        }

        private void talk(Socket client, String rcptReply) throws IOException {
            try (BufferedReader in =
                    new BufferedReader(
                            new InputStreamReader(
                                    client.getInputStream(), StandardCharsets.UTF_8))) {
                converse(in, client.getOutputStream(), rcptReply);
            }
        }

        private void converse(BufferedReader in, OutputStream out, String rcptReply)
                throws IOException {
            reply(out, "220 stub ESMTP");
            String line;
            while ((line = in.readLine()) != null) {
                String command = line.toUpperCase(java.util.Locale.ROOT);
                if (command.startsWith("EHLO") || command.startsWith("HELO")) {
                    reply(out, "250 stub");
                } else if (command.startsWith("MAIL FROM")) {
                    reply(out, "250 OK");
                } else if (command.startsWith("RCPT TO")) {
                    reply(out, rcptReply);
                } else if (command.startsWith("DATA")) {
                    reply(out, "354 go ahead");
                    StringBuilder message = new StringBuilder();
                    while ((line = in.readLine()) != null && !line.equals(".")) {
                        message.append(line).append('\n');
                    }
                    data.add(message.toString());
                    reply(out, "250 queued");
                } else if (command.startsWith("RSET") || command.startsWith("NOOP")) {
                    reply(out, "250 OK");
                } else if (command.startsWith("QUIT")) {
                    reply(out, "221 bye");
                    return;
                } else {
                    reply(out, "502 not implemented");
                }
            }
        }

        private static void reply(OutputStream out, String line) throws IOException {
            out.write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        @Override
        public void close() throws IOException {
            server.close();
            thread.interrupt();
        }
    }

    private SmtpStub stub;

    @AfterEach
    void stopStub() throws IOException {
        if (stub != null) {
            stub.close();
        }
    }

    private static EmailCaseSender senderFor(int port, Duration readTimeout) {
        return senderFor(port, readTimeout, Duration.ofSeconds(30));
    }

    private static EmailCaseSender senderFor(int port, Duration readTimeout, Duration deadline) {
        EmailSenderProperties properties =
                new EmailSenderProperties(
                        "127.0.0.1",
                        port,
                        "noreply@kommunfix.example",
                        "kommunfix.example",
                        Duration.ofSeconds(2),
                        readTimeout,
                        Duration.ofSeconds(2),
                        deadline);
        StorageService storage = mock(StorageService.class);
        when(storage.open(IMAGE_KEY.toString()))
                .thenAnswer(call ->
                        Optional.of(new StoredObject(new ByteArrayInputStream(JPEG), JPEG.length)));
        SendSockets sockets = new SendSockets();
        return new EmailCaseSender(
                NotificationConfiguration.mailSender(properties, sockets),
                sockets,
                storage,
                properties);
    }

    private static CaseMessage message(UUID caseId) {
        return new CaseMessage(
                caseId,
                "kommun-1480@kommunfix.example",
                "Göteborg",
                "Trasig gatlykta",
                "Gatubelysning",
                "Lyktan lyser inte.",
                57.7066,
                11.9668,
                IMAGE_KEY,
                Instant.parse("2026-12-06T10:15:30Z"));
    }

    private static SmtpStub stub(String rcptReply) {
        try {
            return new SmtpStub(rcptReply, false);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void anAcceptedMessageCarriesTheCaseMessageIdOverTheWire() {
        stub = stub("250 OK");
        UUID caseId = UUID.fromString("22222222-2222-4222-8222-222222222222");

        assertThatCode(() -> senderFor(stub.port(), Duration.ofSeconds(2)).send(message(caseId)))
                .doesNotThrowAnyException();

        assertThat(stub.data).hasSize(1);
        assertThat(stub.data.get(0))
                .contains("Message-ID: <case-" + caseId + "@kommunfix.example>")
                .contains("Auto-Submitted: auto-generated")
                .contains("To: kommun-1480@kommunfix.example");
    }

    @Test
    void aRetryCarriesTheSameMessageIdSoTheRecipientCanSpotTheDuplicate() {
        stub = stub("250 OK");
        UUID caseId = UUID.randomUUID();
        EmailCaseSender sender = senderFor(stub.port(), Duration.ofSeconds(2));

        sender.send(message(caseId));
        sender.send(message(caseId));

        assertThat(stub.data).hasSize(2);
        String messageId = "Message-ID: <case-" + caseId + "@kommunfix.example>";
        assertThat(stub.data.get(0)).contains(messageId);
        assertThat(stub.data.get(1)).contains(messageId);
    }

    @Test
    void anAddressTheServerRejectsWith550IsPermanent() {
        stub = stub("550 5.1.1 No such user");

        assertThatThrownBy(() ->
                        senderFor(stub.port(), Duration.ofSeconds(2))
                                .send(message(UUID.randomUUID())))
                .isInstanceOf(PermanentDeliveryFailureException.class)
                .hasMessageContaining("550");
        assertThat(stub.data).isEmpty();
    }

    @Test
    void anAddressTheServerDefersWith451IsTemporary() {
        stub = stub("451 4.3.0 Try again later");

        assertThatThrownBy(() ->
                        senderFor(stub.port(), Duration.ofSeconds(2))
                                .send(message(UUID.randomUUID())))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
    }

    @Test
    void aServerThatNeverAnswersIsGivenUpAfterTheReadTimeout() throws IOException {
        stub = new SmtpStub("250 OK", true);

        long started = System.nanoTime();
        assertThatThrownBy(() ->
                        senderFor(stub.port(), Duration.ofSeconds(1))
                                .send(message(UUID.randomUUID())))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
        Duration took = Duration.ofNanos(System.nanoTime() - started);

        assertThat(took)
                .isGreaterThanOrEqualTo(Duration.ofMillis(900))
                .isLessThan(Duration.ofSeconds(10));
    }

    /**
     * The deadline closes the connection itself; the send does not just carry on in the background.
     * Here the server greets, then never answers EHLO, and the read timeout (30 s) is far beyond
     * the deadline (1 s): the attempt must end at the deadline, and the server must see the
     * connection closed right then. After the deadline not one more byte of the message can go out.
     */
    @Test
    void theDeadlineClosesTheConnectionToTheMailServer() throws Exception {
        java.util.concurrent.CompletableFuture<Long> closedAt =
                new java.util.concurrent.CompletableFuture<>();
        try (ServerSocket server = new ServerSocket(0)) {
            Thread.ofVirtual()
                    .start(() -> {
                        try (Socket client = server.accept()) {
                            OutputStream out = client.getOutputStream();
                            out.write("220 stub ESMTP\r\n".getBytes(StandardCharsets.UTF_8));
                            out.flush();
                            while (client.getInputStream().read() != -1) {
                                // Reads EHLO and whatever follows, never answers.
                            }
                            closedAt.complete(System.nanoTime());
                        } catch (IOException e) {
                            closedAt.complete(System.nanoTime());
                        }
                    });
            EmailCaseSender sender =
                    senderFor(server.getLocalPort(), Duration.ofSeconds(30), Duration.ofSeconds(1));

            long started = System.nanoTime();
            assertThatThrownBy(() -> sender.send(message(UUID.randomUUID())))
                    .isInstanceOf(DeliveryFailedException.class)
                    .isNotInstanceOf(PermanentDeliveryFailureException.class)
                    .hasMessageContaining("did not finish within");
            Duration took = Duration.ofNanos(System.nanoTime() - started);
            long closed = closedAt.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertThat(took)
                    .isGreaterThanOrEqualTo(Duration.ofMillis(900))
                    .isLessThan(Duration.ofSeconds(5));
            assertThat(Duration.ofNanos(closed - started)).isLessThan(Duration.ofSeconds(5));
        }
    }

    @Test
    void aServerThatIsNotThereIsTemporary() throws IOException {
        int closedPort;
        try (ServerSocket free = new ServerSocket(0)) {
            closedPort = free.getLocalPort();
        }

        assertThatThrownBy(() ->
                        senderFor(closedPort, Duration.ofSeconds(1))
                                .send(message(UUID.randomUUID())))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
    }
}
