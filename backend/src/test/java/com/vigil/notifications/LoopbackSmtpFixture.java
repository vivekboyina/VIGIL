package com.vigil.notifications;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

final class LoopbackSmtpFixture implements AutoCloseable {
    enum Reply { ACCEPT, REJECT, LOSE_ACK }

    record Delivery(MimeMessage message, String recipient) {}

    private final ServerSocket relay;
    private final BlockingQueue<Reply> replies = new LinkedBlockingQueue<>();
    private final List<Delivery> deliveries = new CopyOnWriteArrayList<>();
    private final List<Exception> failures = new CopyOnWriteArrayList<>();
    private final ExecutorService sessions = Executors.newVirtualThreadPerTaskExecutor();
    private volatile Pause pause;

    LoopbackSmtpFixture() throws IOException {
        relay = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        sessions.execute(() -> {
            while (!relay.isClosed()) {
                try {
                    Socket client = relay.accept();
                    sessions.execute(() -> handle(client));
                } catch (IOException failure) {
                    if (!relay.isClosed()) {
                        failures.add(failure);
                    }
                }
            }
        });
    }

    int port() {
        return relay.getLocalPort();
    }

    void reply(Reply reply) {
        replies.add(reply);
    }

    Pause pauseAfterData() {
        pause = new Pause();
        return pause;
    }

    List<Delivery> deliveries() {
        return List.copyOf(deliveries);
    }

    void reset() {
        if (!failures.isEmpty()) {
            throw new AssertionError("SMTP fixture failed", failures.getFirst());
        }
        replies.clear();
        deliveries.clear();
        pause = null;
    }

    private void handle(Socket client) {
        try (client;
             var input = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
             var output = new BufferedWriter(new OutputStreamWriter(client.getOutputStream(), StandardCharsets.US_ASCII))) {
            client.setSoTimeout(10_000);
            respond(output, "220 loopback fixture");
            String recipient = "";
            for (String line; (line = input.readLine()) != null; ) {
                if (line.startsWith("RCPT TO:")) {
                    recipient = line.substring("RCPT TO:".length()).strip();
                }
                switch (line.split(" ", 2)[0]) {
                    case "DATA" -> {
                        if (!receive(input, output, recipient)) {
                            return;
                        }
                    }
                    case "QUIT" -> {
                        respond(output, "221 goodbye");
                        return;
                    }
                    default -> respond(output, "250 OK");
                }
            }
        } catch (Exception failure) {
            failures.add(failure);
        }
    }

    private boolean receive(BufferedReader input, BufferedWriter output, String recipient) throws Exception {
        respond(output, "354 end with a dot");
        var body = new StringBuilder();
        for (String line; (line = input.readLine()) != null && !line.equals("."); ) {
            body.append(line.startsWith("..") ? line.substring(1) : line).append("\r\n");
        }
        var content = new ByteArrayInputStream(body.toString().getBytes(StandardCharsets.US_ASCII));
        deliveries.add(new Delivery(new MimeMessage(Session.getInstance(new Properties()), content), recipient));
        Pause hold = pause;
        if (hold != null) {
            hold.arrived.countDown();
            if (!hold.release.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("No release for paused fixture.");
            }
        }
        Reply outcome = replies.poll();
        if (outcome == Reply.LOSE_ACK) {
            return false;
        }
        respond(output, outcome == Reply.REJECT ? "451 transient private-relay-detail" : "250 accepted");
        return true;
    }

    private static void respond(BufferedWriter output, String line) throws IOException {
        output.write(line + "\r\n");
        output.flush();
    }

    @Override
    public void close() throws IOException {
        relay.close();
        sessions.close();
    }

    static final class Pause implements AutoCloseable {
        private final CountDownLatch arrived = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        boolean awaitData() throws InterruptedException {
            return arrived.await(15, TimeUnit.SECONDS);
        }

        @Override
        public void close() {
            release.countDown();
        }
    }
}
