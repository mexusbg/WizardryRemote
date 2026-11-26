package app.wizardryremote;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.SocketFactory;

/** Interactive pointer frames must not wait for Nagle's small-packet batching. */
final class LowLatencySocketFactory extends SocketFactory {
    private final SocketFactory delegate = SocketFactory.getDefault();

    private Socket configure(Socket socket) throws IOException {
        try {
            socket.setTcpNoDelay(true);
            return socket;
        } catch (IOException error) {
            try { socket.close(); } catch (IOException ignored) { }
            throw error;
        }
    }

    @Override public Socket createSocket() throws IOException {
        return configure(delegate.createSocket());
    }

    @Override public Socket createSocket(String host, int port) throws IOException {
        return configure(delegate.createSocket(host, port));
    }

    @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
        return configure(delegate.createSocket(host, port, local, localPort));
    }

    @Override public Socket createSocket(InetAddress host, int port) throws IOException {
        return configure(delegate.createSocket(host, port));
    }

    @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
        return configure(delegate.createSocket(host, port, local, localPort));
    }
}
