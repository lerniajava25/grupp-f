package se.kommunfix.notification;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import javax.net.SocketFactory;

/**
 * The socket factory of the SMTP client ({@code mail.smtp.socketFactory}): it remembers the sockets
 * of the send that runs on the current thread, so that {@link EmailCaseSender} can close them at
 * its deadline. Closing a socket ends every read and write on it at once, from any thread: after
 * the deadline not one more byte of the message goes out, whatever the sending thread is doing at
 * that moment.
 */
final class SendSockets extends SocketFactory {

    /** The sockets of one send. Once closed, a socket it is given later is closed at once. */
    static final class Send {
        private final List<Socket> sockets = new ArrayList<>();
        private boolean closed;

        synchronized void add(Socket socket) {
            if (closed) {
                closeQuietly(socket);
                return;
            }
            sockets.add(socket);
        }

        /** Closes every socket of this send, now and later. Safe from any thread. */
        synchronized void closeAll() {
            closed = true;
            for (Socket socket : sockets) {
                closeQuietly(socket);
            }
        }

        private static void closeQuietly(Socket socket) {
            try {
                socket.close();
            } catch (IOException e) {
                // Closing is all that matters; a socket that fails to close is gone anyway.
            }
        }
    }

    private final ThreadLocal<Send> current = new ThreadLocal<>();

    /** Starts tracking a new send on the current thread. */
    Send begin() {
        Send send = new Send();
        bind(send);
        return send;
    }

    /** Tracks the sockets the current thread opens from now on in {@code send}. */
    void bind(Send send) {
        current.set(send);
    }

    /** Stops tracking on the current thread. */
    void end() {
        current.remove();
    }

    private Socket tracked(Socket socket) {
        Send send = current.get();
        if (send != null) {
            send.add(socket);
        }
        return socket;
    }

    @Override
    public Socket createSocket() {
        return tracked(new Socket());
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return tracked(new Socket(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
            throws IOException {
        return tracked(new Socket(host, port, localHost, localPort));
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return tracked(new Socket(host, port));
    }

    @Override
    public Socket createSocket(
            InetAddress address, int port, InetAddress localAddress, int localPort)
            throws IOException {
        return tracked(new Socket(address, port, localAddress, localPort));
    }
}
