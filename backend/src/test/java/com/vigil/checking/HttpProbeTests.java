package com.vigil.checking;

import com.vigil.network.PublicHttpTarget;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class HttpProbeTests {
    private static final String TARGET = "http://status.example.invalid/check?q=value";
    private static final Duration BUDGET = Duration.ofSeconds(5);

    @ParameterizedTest
    @CsvSource({"204,204,UP", "200,204,DOWN", "500,204,DOWN", "302,204,DOWN", "302,302,UP"})
    void checksExpectedStatusAndNeverFollowsRedirects(int status, int expected, CheckOutcome expectedOutcome) throws Exception {
        var request = new CompletableFuture<String>();
        try (var relay = new ProbeRelayFixture(0, socket -> {
            request.complete(ProbeRelayFixture.request(socket.getInputStream()));
            String location = status == 302 ? "Location: http://127.0.0.1/redirect\r\n" : "";
            ProbeRelayFixture.respond(socket, status, location);
        })) {
            var resolutionCount = new AtomicInteger();
            var probe = new HttpProbe(relay.port(), BUDGET, hostname -> {
                assertThat(hostname).isEqualTo("status.example.invalid");
                resolutionCount.incrementAndGet();
                return addresses("8.8.8.8");
            });
            var result = probe.execute(TARGET, expected);
            assertThat(result.outcome()).isEqualTo(expectedOutcome);
            assertThat(result.statusCode()).isEqualTo(status);
            assertThat(result.failureReason()).isEqualTo(expectedOutcome == CheckOutcome.UP ? null : FailureReason.STATUS_MISMATCH);
            assertThat(resolutionCount).hasValue(1);
            assertThat(request.get(2, TimeUnit.SECONDS)).startsWith("GET /check?q=value HTTP/1.1\r\n")
                    .contains("Host: status.example.invalid\r\n");
            assertThat(relay.destination()).isEqualTo(new ProbeRelayFixture.Destination(address("8.8.8.8"), 80));
        }
    }

    @Test
    void pinsTheApprovedAddressWhenDnsWouldRebindAndRejectsTheNextResolution() throws Exception {
        var calls = new AtomicInteger();
        try (var relay = new ProbeRelayFixture(0, socket -> {
            ProbeRelayFixture.request(socket.getInputStream());
            ProbeRelayFixture.respond(socket, 204, "");
        })) {
            var probe = new HttpProbe(relay.port(), BUDGET, host ->
                    addresses(calls.getAndIncrement() == 0 ? "8.8.8.8" : "127.0.0.1"));
            assertThat(probe.execute(TARGET, 204).outcome()).isEqualTo(CheckOutcome.UP);
            assertThat(relay.destination().address()).isEqualTo(address("8.8.8.8"));
            assertThat(probe.execute(TARGET, 204).failureReason()).isEqualTo(FailureReason.BLOCKED_TARGET);
            assertThat(calls).hasValue(2);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.1", "127.0.0.1", "169.254.169.254", "192.0.2.5", "100.64.1.2", "224.0.0.1",
            "255.255.255.255", "::1", "::ffff:127.0.0.1", "fe80::1", "fc00::1", "2001:db8::1", "2002:7f00:1::1"})
    void rejectsAnyPrivateOrSpecialUseAddressInMixedDnsAnswers(String forbidden) throws Exception {
        try (var relay = new ProbeRelayFixture(0, socket -> {})) {
            var probe = new HttpProbe(relay.port(), BUDGET, host -> addresses("8.8.8.8", forbidden));
            var result = probe.execute(TARGET, 204);
            assertThat(result.failureReason()).isEqualTo(FailureReason.BLOCKED_TARGET);
            assertThat(result.statusCode()).isNull();
            assertThat(relay.dialed()).isFalse();
        }
    }

    @Test
    void acceptsPublicIpv6AndSendsItAsAnIpv6SockAddress() throws Exception {
        String ipv6 = "2606:4700:4700::1111";
        try (var relay = new ProbeRelayFixture(0, socket -> {
            ProbeRelayFixture.request(socket.getInputStream());
            ProbeRelayFixture.respond(socket, 204, "");
        })) {
            var probe = new HttpProbe(relay.port(), BUDGET, host -> addresses(ipv6));
            assertThat(probe.execute(TARGET, 204).outcome()).isEqualTo(CheckOutcome.UP);
            assertThat(relay.destination().address()).isEqualTo(address(ipv6));
        }
        assertThat(PublicHttpTarget.parse("https://[::ffff:808:808]")).isNull();
    }

    @Test
    void blocksWithoutConfiguredRelayAndClassifiesPolicyRefusal() throws Exception {
        var disabled = new HttpProbe(0, BUDGET, host -> {
            throw new AssertionError("A disabled probe must not resolve DNS.");
        });
        assertThat(disabled.execute(TARGET, 204).failureReason()).isEqualTo(FailureReason.BLOCKED_TARGET);
        try (var relay = new ProbeRelayFixture(2, socket -> {})) {
            var probe = new HttpProbe(relay.port(), BUDGET, host -> addresses("8.8.8.8"));
            assertThat(probe.execute(TARGET, 204).failureReason()).isEqualTo(FailureReason.BLOCKED_TARGET);
        }
    }

    @Test
    void classifiesDnsFailureAndDoesNotDial() throws Exception {
        try (var relay = new ProbeRelayFixture(0, socket -> {})) {
            var probe = new HttpProbe(relay.port(), BUDGET, host -> { throw new UnknownHostException(); });
            assertThat(probe.execute(TARGET, 204).failureReason()).isEqualTo(FailureReason.DNS_ERROR);
            assertThat(relay.dialed()).isFalse();
        }
    }

    @Test
    void classifiesConnectionFailure() throws Exception {
        int refusedPort;
        try (var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            refusedPort = socket.getLocalPort();
        }
        var refused = new HttpProbe(refusedPort, BUDGET, host -> addresses("8.8.8.8"));
        assertThat(refused.execute(TARGET, 204).failureReason()).isEqualTo(FailureReason.CONNECTION_ERROR);
    }

    @Test
    void tlsUsesOriginalHostnameThroughThePinnedTunnel(@TempDir Path dir) throws Exception {
        var keystore = testKeyStore(dir);
        var keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(keystore.store(), keystore.password());
        var serverTls = SSLContext.getInstance("TLS");
        serverTls.init(keys.getKeyManagers(), null, null);
        var trustStore = KeyStore.getInstance("PKCS12");
        trustStore.load(null, null);
        trustStore.setCertificateEntry("fixture", keystore.store().getCertificate("fixture"));
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trustStore);
        var clientTls = SSLContext.getInstance("TLS");
        clientTls.init(null, trust.getTrustManagers(), null);
        for (boolean matching : new boolean[]{true, false}) {
            var request = new CompletableFuture<String>();
            try (var relay = new ProbeRelayFixture(0, socket -> {
                try (var tls = (SSLSocket) serverTls.getSocketFactory()
                        .createSocket(socket, "localhost", socket.getPort(), false)) {
                    tls.setUseClientMode(false);
                    request.complete(ProbeRelayFixture.request(tls.getInputStream()));
                    ProbeRelayFixture.respond(tls, 204, "");
                }
            })) {
                String host = matching ? "status.example.invalid" : "different.example.invalid";
                var probe = new HttpProbe(relay.port(), BUDGET, name -> addresses("8.8.8.8"), clientTls);
                var result = probe.execute("https://" + host + "/check", 204);
                assertThat(relay.destination()).isEqualTo(new ProbeRelayFixture.Destination(address("8.8.8.8"), 443));
                if (matching) {
                    assertThat(result.outcome()).isEqualTo(CheckOutcome.UP);
                    assertThat(request.get(2, TimeUnit.SECONDS)).contains("Host: " + host + "\r\n");
                } else {
                    assertThat(result.failureReason()).isEqualTo(FailureReason.TLS_ERROR);
                    assertThat(request.isDone()).isFalse();
                }
            }
        }
    }

    @Test
    void stalledRelayHandshakeUsesTheThreeSecondConnectionCap() throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(6000);
            var ended = new CompletableFuture<Integer>();
            Thread.startVirtualThread(() -> {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(6000);
                    socket.getInputStream().readNBytes(3);
                    ended.complete(socket.getInputStream().read());
                } catch (Exception ex) {
                    ended.completeExceptionally(ex);
                }
            });
            var probe = new HttpProbe(server.getLocalPort(), Duration.ofSeconds(10), host -> addresses("8.8.8.8"));
            var result = probe.execute(TARGET, 204);
            assertThat(result.failureReason()).isEqualTo(FailureReason.TIMEOUT);
            assertThat(result.durationMs()).isBetween(2800L, 5500L);
            assertThat(ended.get(2, TimeUnit.SECONDS)).isEqualTo(-1);
        }
    }

    @Test
    void productionHeaderDeadlineClosesTheTunnel() throws Exception {
        var disconnected = new CompletableFuture<Integer>();
        try (var relay = new ProbeRelayFixture(0, socket -> {
            ProbeRelayFixture.request(socket.getInputStream());
            disconnected.complete(socket.getInputStream().read());
        })) {
            var probe = new HttpProbe(relay.port());
            var result = probe.execute("http://8.8.8.8/check", 204);
            assertThat(result.failureReason()).isEqualTo(FailureReason.TIMEOUT);
            assertThat(result.durationMs()).isBetween(9500L, 13000L);
            assertThat(disconnected.get(2, TimeUnit.SECONDS)).isEqualTo(-1);
        }
    }

    @Test
    void dnsTimeoutCancelsTheLookupWithoutDialing() throws Exception {
        var cancelled = new CountDownLatch(1);
        try (var relay = new ProbeRelayFixture(0, socket -> {})) {
            var stalledDns = new HttpProbe(relay.port(), Duration.ofMillis(100), host -> {
                try {
                    Thread.sleep(Duration.ofSeconds(30));
                } catch (InterruptedException ex) {
                    cancelled.countDown();
                }
                return addresses("8.8.8.8");
            });
            assertThat(stalledDns.execute(TARGET, 204).failureReason()).isEqualTo(FailureReason.TIMEOUT);
            assertThat(cancelled.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(relay.dialed()).isFalse();
        }
    }

    @Test
    void measuresThroughHeadersAndAbandonsUnfinishedBody() throws Exception {
        var disconnected = new CompletableFuture<Integer>();
        try (var relay = new ProbeRelayFixture(0, socket -> {
            ProbeRelayFixture.request(socket.getInputStream());
            Thread.sleep(Duration.ofMillis(60));
            socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 1000000\r\n\r\n"
                    + "sensitive-body").getBytes(StandardCharsets.US_ASCII));
            disconnected.complete(socket.getInputStream().read());
        })) {
            var probe = new HttpProbe(relay.port(), BUDGET, host -> addresses("8.8.8.8"));
            var result = probe.execute(TARGET, 200);
            assertThat(result.outcome()).isEqualTo(CheckOutcome.UP);
            assertThat(result.durationMs()).isBetween(50L, 2500L);
            assertThat(disconnected.get(2, TimeUnit.SECONDS)).isEqualTo(-1);
        }
    }

    private static InetAddress address(String literal) throws UnknownHostException {
        return InetAddress.getByName(literal);
    }

    private static TestKeyStore testKeyStore(Path dir) throws Exception {
        String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        Path keytool = Path.of(System.getProperty("java.home"), "bin", executable);
        Path file = dir.resolve("fixture.p12");
        String password = UUID.randomUUID().toString();
        var command = new ProcessBuilder(keytool.toString(), "-genkeypair", "-keyalg", "RSA", "-keysize", "2048",
                "-alias", "fixture", "-dname", "CN=status.example.invalid", "-ext", "SAN=dns:status.example.invalid",
                "-validity", "1", "-keystore", file.toString(), "-storetype", "PKCS12",
                "-storepass:env", "VIGIL_TEST_KEYSTORE_PASSWORD")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        command.environment().put("VIGIL_TEST_KEYSTORE_PASSWORD", password);
        Process process = command.start();
        try {
            assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isZero();
        } finally {
            process.destroyForcibly();
        }
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(file)) {
            store.load(input, password.toCharArray());
        }
        return new TestKeyStore(store, password.toCharArray());
    }

    private record TestKeyStore(KeyStore store, char[] password) {}

    private static InetAddress[] addresses(String... literals) throws UnknownHostException {
        InetAddress[] result = new InetAddress[literals.length];
        for (int i = 0; i < literals.length; i++) {
            result[i] = address(literals[i]);
        }
        return result;
    }
}
