package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The socket factory the SMTP client uses: it remembers the sockets one send opens, so the deadline
 * can close them. Closing a socket stops every read and write on it at once, from any thread.
 */
class SendSocketsTest {

    @Test
    void theSocketsOfASendAreClosedTogether() throws Exception {
        SendSockets sockets = new SendSockets();
        try (ServerSocket server = new ServerSocket(0)) {
            SendSockets.Send send = sockets.begin();
            Socket socket = sockets.createSocket();
            socket.connect(new InetSocketAddress("127.0.0.1", server.getLocalPort()));
            sockets.end();

            send.closeAll();

            assertThat(socket.isClosed()).isTrue();
        }
    }

    @Test
    void aSocketOpenedOutsideASendIsNotTracked() throws Exception {
        SendSockets sockets = new SendSockets();
        SendSockets.Send send = sockets.begin();
        sockets.end();

        Socket other = sockets.createSocket();
        send.closeAll();

        assertThat(other.isClosed()).isFalse();
        other.close();
    }

    @Test
    void aSocketOpenedAfterTheDeadlineIsClosedAtOnce() throws Exception {
        SendSockets sockets = new SendSockets();
        SendSockets.Send send = sockets.begin();
        send.closeAll();

        Socket late = sockets.createSocket();

        assertThat(late.isClosed()).isTrue();
        sockets.end();
    }

    @Test
    void everyFactoryMethodTracksItsSocket() throws Exception {
        SendSockets sockets = new SendSockets();
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            SendSockets.Send send = sockets.begin();
            List<Socket> opened =
                    List.of(
                            sockets.createSocket("127.0.0.1", port),
                            sockets.createSocket(java.net.InetAddress.getLoopbackAddress(), port));
            sockets.end();

            send.closeAll();

            assertThat(opened).allMatch(Socket::isClosed);
        }
    }
}
