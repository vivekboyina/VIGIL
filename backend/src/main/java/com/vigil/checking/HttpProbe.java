package com.vigil.checking;

import com.vigil.network.PublicHttpTarget;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ProxySelector;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class HttpProbe {
    private static final Duration DEADLINE = Duration.ofSeconds(10);
    static final int MAX_PROBES = 8;

    private final int relayPort;
    private final Duration timeout;
    private final Resolver resolver;
    private final SSLContext tls;
    private final Semaphore dnsSlots = new Semaphore(MAX_PROBES);

    @Autowired
    HttpProbe(@Value("${vigil.probes.socks-port}") int relayPort) {
        this(relayPort, DEADLINE, InetAddress::getAllByName);
    }

    HttpProbe(int relayPort, Duration timeout, Resolver resolver) {
        this(relayPort, timeout, resolver, defaultTls());
    }

    HttpProbe(int relayPort, Duration timeout, Resolver resolver, SSLContext tls) {
        if (relayPort < 0 || relayPort > 65535) {
            throw new IllegalArgumentException("The probe relay port must be between 0 and 65535.");
        }
        this.relayPort = relayPort;
        this.timeout = timeout;
        this.resolver = resolver;
        this.tls = tls;
    }

    ProbeObservation execute(String url, int expectedStatus) throws InterruptedException {
        ProbeDeadline deadline = ProbeDeadline.start(timeout);
        URI target = PublicHttpTarget.parse(url);
        if (relayPort == 0 || target == null) {
            return failed(deadline, FailureReason.BLOCKED_TARGET);
        }
        try {
            InetAddress approved = approvedAddress(target.getHost(), deadline);
            try (var proxy = new PinnedProxy(target, approved, relayPort, deadline)) {
                return send(target, expectedStatus, deadline, proxy);
            }
        } catch (TimeoutException | SocketTimeoutException ex) {
            return failed(deadline, FailureReason.TIMEOUT);
        } catch (ExecutionException ex) {
            return failed(deadline, classify(ex));
        } catch (IOException ex) {
            return failed(deadline, classify(ex));
        }
    }

    private InetAddress approvedAddress(String host, ProbeDeadline deadline)
            throws InterruptedException, ExecutionException, TimeoutException, IOException {
        InetAddress[] answers;
        if (host.startsWith("[") || host.matches("[0-9.]+")) {
            answers = new InetAddress[]{InetAddress.getByName(host)};
        } else {
            if (!dnsSlots.tryAcquire()) {
                throw new UnknownHostException("Probe DNS capacity is unavailable.");
            }
            FutureTask<InetAddress[]> task = new FutureTask<>(() -> resolver.lookup(host));
            Thread.startVirtualThread(() -> {
                try {
                    task.run();
                } finally {
                    dnsSlots.release();
                }
            });
            try {
                answers = task.get(deadline.remainingNanos(), TimeUnit.NANOSECONDS);
            } finally {
                task.cancel(true);
            }
        }
        if (answers.length == 0) {
            throw new UnknownHostException("The destination has no address.");
        }
        if (!Arrays.stream(answers).allMatch(PublicHttpTarget::isPublic)) {
            throw new ProbeRejectedException();
        }
        return answers[0];
    }

    private ProbeObservation send(URI target, int expectedStatus, ProbeDeadline deadline, PinnedProxy proxy)
            throws InterruptedException, SocketTimeoutException, TimeoutException {
        proxy.start();
        SSLParameters tlsParameters = new SSLParameters();
        tlsParameters.setEndpointIdentificationAlgorithm("HTTPS");
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(PinnedProxy.CONNECT_TIMEOUT_MILLIS))
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .proxy(ProxySelector.of(proxy.address()))
                .sslContext(tls)
                .sslParameters(tlsParameters)
                .build();
        try {
            HttpRequest request = HttpRequest.newBuilder(target)
                    .timeout(Duration.ofNanos(deadline.remainingNanos())).GET().build();
            var future = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
            try {
                HttpResponse<InputStream> response = future.get(deadline.remainingNanos(), TimeUnit.NANOSECONDS);
                try {
                    deadline.remainingNanos();
                    int status = response.statusCode();
                    if (status < 100 || status > 599) {
                        return failed(deadline, FailureReason.CONNECTION_ERROR);
                    }
                    return new ProbeObservation(deadline.elapsedMillis(), status,
                            status == expectedStatus ? null : FailureReason.STATUS_MISMATCH);
                } finally {
                    try {
                        response.body().close();
                    } catch (IOException ignored) {
                        // An observed status is final. Closing abandons the response body.
                    }
                }
            } catch (ExecutionException ex) {
                deadline.remainingNanos();
                var proxyFailure = proxy.failure();
                FailureReason reason = proxyFailure instanceof ProbeRejectedException || proxyFailure instanceof SocketTimeoutException
                        ? classify(proxyFailure) : classify(ex);
                return failed(deadline, reason);
            } finally {
                future.cancel(true);
            }
        } finally {
            client.shutdownNow();
        }
    }

    private static ProbeObservation failed(ProbeDeadline deadline, FailureReason reason) {
        return new ProbeObservation(deadline.elapsedMillis(), null, reason);
    }

    private static SSLContext defaultTls() {
        try {
            return SSLContext.getDefault();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Default TLS validation is unavailable.", ex);
        }
    }

    private static FailureReason classify(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                return FailureReason.TIMEOUT;
            }
            if (cause instanceof ProbeRejectedException) {
                return FailureReason.BLOCKED_TARGET;
            }
            if (cause instanceof UnknownHostException) {
                return FailureReason.DNS_ERROR;
            }
            if (cause instanceof SSLException) {
                return FailureReason.TLS_ERROR;
            }
        }
        return FailureReason.CONNECTION_ERROR;
    }

    @FunctionalInterface
    interface Resolver {
        InetAddress[] lookup(String host) throws UnknownHostException;
    }
}
