package com.vigil.checking;

import com.vigil.identity.security.CurrentUser;
import com.vigil.identity.security.SecurityTestSupport;
import com.vigil.monitors.MonitorProbeClaims;
import com.vigil.monitors.MonitorService;
import java.net.InetAddress;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest
class MonitorConcurrencyIT extends SecurityTestSupport {
    private static final Instant START = Instant.parse("2000-07-15T12:00:00Z");
    private static final ProbeObservation UP = new ProbeObservation(1, 204, null);
    private final AtomicReference<Instant> now = new AtomicReference<>();
    @Autowired private JdbcTemplate db;
    @Autowired private DataSource dataSource;
    @Autowired private HealthCheckService checks;
    @Autowired private MonitorService monitors;
    @Autowired private MonitorProbeClaims claims;
    @Autowired private PlatformTransactionManager transactions;
    @MockitoBean private Clock clock;
    @MockitoBean private HttpProbe probe;
    private CurrentUser owner;
    private MonitorWorkerPool workers;

    @BeforeEach
    void setUp() {
        now.set(START);
        when(clock.instant()).thenAnswer(call -> now.get());
        owner = new CurrentUser(UUID.randomUUID());
        db.update("insert into app_user (id,email,password_hash) values (?,?,?)",
                owner.id(), owner.id() + "@example.org", "worker-fixture");
        workers = new MonitorWorkerPool(checks);
    }

    @AfterEach
    void cleanUp() {
        workers.shutdown();
        db.update("delete from app_user where id=?", owner.id());
    }

    @Test
    void runsEightApiProbesAndKeepsSaturatedQueueUnclaimed() throws Exception {
        prepareProbeConnections();
        var arrived = new CountDownLatch(8);
        var respond = new CountDownLatch(1);
        List<ProbeRelayFixture> relays = new ArrayList<>();
        List<UUID> live = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                String target = target("live" + i);
                live.add(monitor(target));
                var relay = new ProbeRelayFixture(0, socket -> {
                    ProbeRelayFixture.request(socket.getInputStream());
                    arrived.countDown();
                    if (respond.await(10, TimeUnit.SECONDS)) {
                        ProbeRelayFixture.respond(socket, 204, "");
                    }
                });
                relays.add(relay);
                routeProbe(target, relay, Duration.ofSeconds(10));
            }
            var scheduler = new MonitorScheduler(checks, workers);
            scheduler.tick();
            assertThat(arrived.await(8, TimeUnit.SECONDS)).isTrue();
            assertThat(db.queryForObject("""
                    select count(*) from monitor where owner_id=? and claim_token is not null
                    """, Integer.class, owner.id())).isEqualTo(8);

            for (int i = 0; i < 9; i++) {
                String target = target("backlog" + i);
                monitor(target);
                when(probe.execute(target, 204)).thenReturn(UP);
            }
            scheduler.tick();
            scheduler.tick();
            assertThat(workers.queuedAttempts()).isEqualTo(8);
            assertThat(workers.availableSlots()).isZero();
            assertThat(db.queryForObject("""
                    select count(*) from monitor where owner_id=? and name like 'backlog%' and claim_token is not null
                    """, Integer.class, owner.id())).isZero();
            monitors.pause(owner, live.get(0));
            monitors.delete(owner, live.get(1));

            respond.countDown();
            await(() -> totalResults() == 14);
            assertThat(count(live.get(0))).isZero();
            assertThat(count(live.get(1))).isZero();
            scheduler.tick();
            await(() -> totalResults() == 15);
            assertThat(db.queryForObject("""
                    select count(*) from (
                        select c.monitor_id from check_result c join monitor m on m.id=c.monitor_id
                        where m.owner_id=? group by c.monitor_id having count(*) > 1
                    ) duplicates
                    """, Integer.class, owner.id())).isZero();
        } finally {
            respond.countDown();
            for (var relay : relays) {
                relay.close();
            }
        }
    }

    @Test
    void timeoutAndWorkerFailureDoNotBlockHealthyMonitor() throws Exception {
        String slow = target("slow");
        String failed = target("failed");
        String healthy = target("healthy");
        UUID slowId = monitor(slow);
        UUID failedId = monitor(failed);
        UUID healthyId = monitor(healthy);
        var failure = new CountDownLatch(1);
        when(probe.execute(failed, 204)).thenAnswer(call -> {
            failure.countDown();
            throw new IllegalStateException("worker fixture");
        });
        when(probe.execute(healthy, 204)).thenReturn(UP);
        try (var relay = new ProbeRelayFixture(0, socket -> {
            ProbeRelayFixture.request(socket.getInputStream());
            socket.getInputStream().read(); // Hold the response until the real HTTP client cancels.
        })) {
            routeProbe(slow, relay, Duration.ofMillis(800));
            new MonitorScheduler(checks, workers).tick();
            assertThat(failure.await(5, TimeUnit.SECONDS)).isTrue();
            await(() -> count(healthyId) == 1 && count(slowId) == 1);
            assertThat(db.queryForObject("select failure_reason from check_result where monitor_id=?",
                    String.class, slowId)).isEqualTo("TIMEOUT");
            assertThat(count(failedId)).isZero();
        }
    }

    @Test
    void expiredCompletionCannotOverwriteNewerObservation() throws Exception {
        String target = target("superseded");
        UUID id = monitor(target);
        when(probe.execute(target, 204)).thenReturn(UP);
        var tx = new TransactionTemplate(transactions);
        var abandoned = tx.execute(status -> claims.claim(owner, id)).orElseThrow();
        now.set(START.plusSeconds(30));
        new MonitorScheduler(checks, workers).tick();
        await(() -> count(id) == 1);

        assertThat(tx.execute(status -> claims.complete(abandoned, CheckOutcome.DOWN)).isEmpty()).isTrue();
        assertThat(db.queryForObject("select latest_outcome from monitor where id=?", String.class, id)).isEqualTo("UP");
        assertThat(count(id)).isEqualTo(1);
    }

    @Test
    void interruptedShutdownLeavesClaimForAFreshPoolToRecover() throws Exception {
        String target = target("interrupted");
        UUID id = monitor(target);
        var started = new CountDownLatch(1);
        var cancelled = new CountDownLatch(1);
        when(probe.execute(target, 204)).thenAnswer(call -> {
            started.countDown();
            try {
                new CountDownLatch(1).await();
                throw new AssertionError("The worker should be interrupted.");
            } finally {
                cancelled.countDown();
            }
        }).thenReturn(UP);
        new MonitorScheduler(checks, workers).tick();
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            var stopped = new CompletableFuture<Void>();
            Thread.startVirtualThread(() -> {
                Thread.currentThread().interrupt();
                try {
                    workers.shutdown();
                } finally {
                    stopped.complete(null);
                }
            });
            stopped.get(5, TimeUnit.SECONDS);
        }
        assertThat(cancelled.await(5, TimeUnit.SECONDS)).isTrue();
        workers.shutdown(); // Wait for the interrupted task's connection cleanup.
        assertThat(count(id)).isZero();
        assertThat(db.queryForObject("select claim_token is not null from monitor where id=?", Boolean.class, id))
                .isTrue();

        workers = new MonitorWorkerPool(checks);
        var restarted = new MonitorScheduler(checks, workers);
        now.set(START.plusSeconds(29));
        restarted.tick();
        assertThat(count(id)).isZero();
        now.set(START.plusSeconds(30));
        restarted.tick();
        await(() -> count(id) == 1);
    }

    private void prepareProbeConnections() throws SQLException {
        // Establish probe sessions and control headroom before the timed network fixtures start.
        List<Connection> borrowed = new ArrayList<>();
        try {
            for (int i = 0; i < HttpProbe.MAX_PROBES + 2; i++) {
                borrowed.add(dataSource.getConnection());
            }
        } finally {
            for (Connection connection : borrowed) {
                connection.close();
            }
        }
    }

    private void routeProbe(String target, ProbeRelayFixture relay, Duration timeout) throws Exception {
        var http = new HttpProbe(relay.port(), timeout,
                host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{8, 8, 8, 8})});
        when(probe.execute(target, 204)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return http.execute(target, 204);
        });
    }

    private UUID monitor(String url) {
        UUID id = UUID.randomUUID();
        String name = java.net.URI.create(url).getHost().split("\\.")[0];
        db.update("""
                insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,next_due_at)
                values (?,?,?,?,60,204,?)
                """, id, owner.id(), name, url, OffsetDateTime.ofInstant(START, ZoneOffset.UTC));
        return id;
    }

    private long count(UUID id) {
        return db.queryForObject("select count(*) from check_result where monitor_id=?", Long.class, id);
    }

    private long totalResults() {
        return db.queryForObject("""
                select count(*) from check_result c join monitor m on m.id=c.monitor_id where m.owner_id=?
                """, Long.class, owner.id());
    }

    private static String target(String name) {
        return "http://" + name + ".example.invalid/check";
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(30);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
