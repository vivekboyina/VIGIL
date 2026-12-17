package com.vigil.checking;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class ProbeRelayFixture implements AutoCloseable {
    private final ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    private final CompletableFuture<Destination> destination = new CompletableFuture<>();
    private final Thread worker;
    private volatile Socket accepted;

    ProbeRelayFixture(int reply, Handler handle) throws IOException {
        worker = Thread.startVirtualThread(() -> {
            try (Socket socket = server.accept()) {
                accepted = socket;
                var input = new DataInputStream(socket.getInputStream());
                var output = socket.getOutputStream();
                if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 1 || input.readUnsignedByte() != 0) {
                    throw new IOException("Expected SOCKS5 no-authentication greeting.");
                }
                output.write(new byte[]{5, 0});
                if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 1 || input.readUnsignedByte() != 0) {
                    throw new IOException("Expected SOCKS5 CONNECT.");
                }
                int type = input.readUnsignedByte();
                if (type != 1 && type != 4) {
                    throw new IOException("Expected a numeric destination.");
                }
                InetAddress address = InetAddress.getByAddress(input.readNBytes(type == 1 ? 4 : 16));
                destination.complete(new Destination(address, input.readUnsignedShort()));
                output.write(new byte[]{5, (byte) reply, 0, 1, 0, 0, 0, 0, 0, 0});
                if (reply == 0) {
                    handle.run(socket);
                }
            } catch (Exception ex) {
                destination.completeExceptionally(ex);
            }
        });
    }

    int port() {
        return server.getLocalPort();
    }

    Destination destination() throws Exception {
        return destination.get(5, TimeUnit.SECONDS);
    }

    boolean dialed() {
        return destination.isDone() && !destination.isCompletedExceptionally();
    }

    static void respond(Socket socket, int code, String extraHeaders) throws IOException {
        String message = "HTTP/1.1 " + code + " Fixture\r\n" + extraHeaders + "Content-Length: 0\r\n\r\n";
        socket.getOutputStream().write(message.getBytes(StandardCharsets.US_ASCII));
    }

    static String request(InputStream input) throws IOException {
        int tail = 0;
        var line = new StringBuilder();
        for (int i = 0; i < 8192; i++) {
            int next = input.read();
            if (next < 0) {
                throw new IOException("Incomplete fixture request.");
            }
            line.append((char) next);
            tail = (tail << 8) | next;
            if (tail == 0x0d0a0d0a) {
                return line.toString();
            }
        }
        throw new IOException("Fixture header limit exceeded.");
    }

    @Override
    public void close() throws IOException {
        server.close();
        if (accepted != null) {
            accepted.close();
        }
        worker.interrupt();
        try {
            worker.join(Duration.ofSeconds(2));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    record Destination(InetAddress address, int port) {}

    @FunctionalInterface
    interface Handler {
        void run(Socket socket) throws Exception;
    }
}
