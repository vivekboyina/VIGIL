package com.vigil.checking;

import com.vigil.network.PublicHttpTarget;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

final class PinnedProxy implements AutoCloseable {
    static final int CONNECT_TIMEOUT_MILLIS = 3_000;
    static final int MAX_WIRE_BYTES = 128 * 1024;
    private static final int MAX_PROXY_HEADER_BYTES = 8 * 1024;
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    private final URI target;
    private final InetAddress approved;
    private final int relayPort;
    private final ProbeDeadline deadline;
    private final ServerSocket listener;
    private final Socket upstream = new Socket(Proxy.NO_PROXY);
    private Socket client;
    private boolean closed;
    private volatile IOException failure;

    PinnedProxy(URI target, InetAddress approved, int relayPort, ProbeDeadline deadline) throws IOException {
        this.target = target;
        this.approved = approved;
        this.relayPort = relayPort;
        this.deadline = deadline;
        listener = new ServerSocket(0, 1, LOOPBACK);
    }

    InetSocketAddress address() {
        return new InetSocketAddress(LOOPBACK, listener.getLocalPort());
    }

    void start() {
        Thread.startVirtualThread(this::serveOnce);
    }

    IOException failure() {
        return failure;
    }

    private void serveOnce() {
        try {
            listener.setSoTimeout(deadline.remainingMillis());
            try (Socket accepted = listener.accept()) {
                try {
                    synchronized (this) {
                        if (closed) {
                            return;
                        }
                        client = accepted;
                    }
                    listener.close(); // One client connection and one upstream connection per probe.
                    accepted.setSoTimeout(deadline.remainingMillis());
                    boolean https = "https".equalsIgnoreCase(target.getScheme());
                    readProxyRequest(accepted, https);
                    openTunnel(https ? 443 : 80);
                    if (https) {
                        accepted.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n"
                                .getBytes(StandardCharsets.US_ASCII));
                        Thread.startVirtualThread(() -> forwardTlsClient(accepted));
                    } else {
                        sendOriginRequest();
                    }
                    relay(upstream, accepted);
                } catch (IOException ex) {
                    failure = ex;
                }
            }
        } catch (IOException ex) {
            failure = ex;
        } finally {
            close();
        }
    }

    private void readProxyRequest(Socket accepted, boolean https) throws IOException {
        var input = accepted.getInputStream();
        var headers = new ByteArrayOutputStream();
        int tail = 0;
        while (headers.size() < MAX_PROXY_HEADER_BYTES) {
            int next = input.read();
            if (next < 0) {
                break;
            }
            headers.write(next);
            tail = (tail << 8) | next;
            if (tail == 0x0d0a0d0a) {
                String first = headers.toString(StandardCharsets.US_ASCII).split("\r\n", 2)[0];
                String[] parts = first.split(" ", -1);
                if (parts.length == 3 && "HTTP/1.1".equals(parts[2])
                        && (https ? "CONNECT".equals(parts[0]) && (target.getHost() + ":443").equalsIgnoreCase(parts[1])
                                  : "GET".equals(parts[0]) && matchesOrigin(parts[1]))) {
                    return;
                }
                break;
            }
        }
        throw new ProbeRejectedException();
    }

    private boolean matchesOrigin(String absolute) {
        URI requested = PublicHttpTarget.parse(absolute);
        return requested != null && "http".equalsIgnoreCase(requested.getScheme())
                && target.getHost().equalsIgnoreCase(requested.getHost());
    }

    private void openTunnel(int port) throws IOException {
        if (!PublicHttpTarget.isPublic(approved) || (port != 80 && port != 443)) {
            throw new ProbeRejectedException();
        }
        // Only the loopback relay is dialed locally. SOCKS ATYP carries an exact IPv4 or IPv6 address.
        ProbeDeadline connect = ProbeDeadline.start(Duration.ofMillis(CONNECT_TIMEOUT_MILLIS));
        upstream.connect(new InetSocketAddress(LOOPBACK, relayPort), connectMillis(connect));
        var output = new DataOutputStream(upstream.getOutputStream());
        var input = new DataInputStream(upstream.getInputStream());
        output.write(new byte[]{5, 1, 0});
        if (handshakeByte(input, connect) != 5 || handshakeByte(input, connect) != 0) {
            throw new ProbeRejectedException();
        }
        byte[] address = approved.getAddress();
        output.write(new byte[]{5, 1, 0, (byte) (address.length == 4 ? 1 : 4)});
        output.write(address);
        output.writeShort(port);
        int version = handshakeByte(input, connect);
        int reply = handshakeByte(input, connect);
        int reserved = handshakeByte(input, connect);
        int type = handshakeByte(input, connect);
        if (version != 5 || reserved != 0 || reply == 2) {
            throw new ProbeRejectedException();
        }
        if (reply != 0) {
            throw new IOException("The egress relay could not connect.");
        }
        int length = switch (type) {
            case 1 -> 4;
            case 3 -> handshakeByte(input, connect);
            case 4 -> 16;
            default -> throw new ProbeRejectedException();
        };
        for (int i = 0; i < length + 2; i++) {
            handshakeByte(input, connect);
        }
        connectMillis(connect);
    }

    private int connectMillis(ProbeDeadline connect) throws IOException {
        return Math.min(connect.remainingMillis(), deadline.remainingMillis());
    }

    private int handshakeByte(DataInputStream input, ProbeDeadline connect) throws IOException {
        upstream.setSoTimeout(connectMillis(connect));
        return input.readUnsignedByte();
    }

    private void sendOriginRequest() throws IOException {
        URI ascii = URI.create(target.toASCIIString());
        String path = ascii.getRawPath().isEmpty() ? "/" : ascii.getRawPath();
        if (ascii.getRawQuery() != null) {
            path += "?" + ascii.getRawQuery();
        }
        String request = "GET " + path + " HTTP/1.1\r\nHost: " + ascii.getRawAuthority()
                + "\r\nConnection: close\r\n\r\n";
        upstream.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
    }

    private void forwardTlsClient(Socket accepted) {
        try {
            relay(accepted, upstream);
            upstream.shutdownOutput();
        } catch (IOException ignored) {
            close(); // Either peer may close after the response headers arrive.
        }
    }

    private void relay(Socket source, Socket destination) throws IOException {
        var input = source.getInputStream();
        var output = destination.getOutputStream();
        byte[] buffer = new byte[8192];
        int remaining = MAX_WIRE_BYTES;
        while (remaining > 0) {
            source.setSoTimeout(deadline.remainingMillis());
            int read = input.read(buffer, 0, Math.min(remaining, buffer.length));
            if (read < 0) {
                return;
            }
            output.write(buffer, 0, read);
            remaining -= read;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        closeQuietly(listener);
        closeQuietly(upstream);
        if (client != null) {
            closeQuietly(client);
        }
    }

    private static void closeQuietly(java.io.Closeable socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Cleanup never changes the observed result.
        }
    }
}
