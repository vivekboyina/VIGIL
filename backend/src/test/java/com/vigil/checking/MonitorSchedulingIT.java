package com.vigil.checking;

import com.vigil.identity.security.CurrentUser;
import com.vigil.identity.security.SecurityTestSupport;
import com.vigil.monitors.MonitorProbeClaims;
import com.vigil.monitors.MonitorService;
import com.vigil.monitors.api.UpdateMonitorRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
class MonitorSchedulingIT extends SecurityTestSupport {
    private static final Instant START = Instant.parse("2000-06-15T12:00:00Z");
    private static final ProbeObservation SUCCESS = new ProbeObservation(10, 204, null);
    private final AtomicReference<Instant> now = new AtomicReference<>();
    @Autowired private MonitorScheduler scheduler;
    @Autowired private HealthCheckService checks;
    @Autowired private MonitorService monitors;
    @Autowired private MonitorProbeClaims claims;
    @Autowired private JdbcTemplate db;
    @Autowired private DataSource dataSource;
    @Autowired private PlatformTransactionManager txManager;
    @MockitoBean private Clock clock;
    @MockitoBean private HttpProbe probe;
    private CurrentUser owner;

    @BeforeEach
    void fixtures() {
        now.set(START);
        when(clock.instant()).thenAnswer(call -> now.get());
        owner = new CurrentUser(UUID.randomUUID());
        db.update("insert into app_user (id,email,password_hash) values (?,?,?)",
                owner.id(), owner.id() + "@example.org", "scheduler-fixture");
    }

    @AfterEach
    void removeFixtures() {
        db.update("delete from app_user where id=?", owner.id());
    }

    @Test
    void claimsOldestFirstAndRespectsDifferentIntervalsWithoutCatchup() throws Exception {
        UUID fast = monitor("fast", 60, START.minusSeconds(18000));
        UUID slow = monitor("slow", 120, START);
        UUID future = monitor("future", 60, START.plusSeconds(3600));

        checks.checkNextDue();
        assertThat(count(fast)).isEqualTo(1);
        assertThat(count(slow)).isZero();
        assertThat(due(fast)).isEqualTo(START.plusSeconds(60));
        checks.checkNextDue();
        assertThat(count(slow)).isEqualTo(1);
        assertThat(due(slow)).isEqualTo(START.plusSeconds(120));
        checks.checkNextDue();
        assertThat(count(fast)).isEqualTo(1);
        assertThat(count(future)).isZero();

        now.set(START.plusSeconds(59));
        checks.checkNextDue();
        assertThat(count(fast)).isEqualTo(1);
        now.set(START.plusSeconds(60));
        checks.checkNextDue();
        assertThat(count(fast)).isEqualTo(2);
        assertThat(count(slow)).isEqualTo(1);
        now.set(START.plusSeconds(120));
        checks.checkNextDue();
        checks.checkNextDue();
        assertThat(count(fast)).isEqualTo(3);
        assertThat(count(slow)).isEqualTo(2);
        assertThat(count(future)).isZero();
    }

    @Test
    void skipsPausedAndDeletedMonitorsAndAppliesEditedIntervalAfterResume() throws Exception {
        UUID paused = monitor("paused", 60, START.minusSeconds(2));
        UUID deleted = monitor("deleted", 60, START.minusSeconds(1));
        monitors.pause(owner, paused);
        monitors.delete(owner, deleted);
        var edit = new UpdateMonitorRequest();
        edit.setIntervalSeconds(180);
        monitors.update(owner, paused, edit);
        scheduler.tick();
        verifyNoInteractions(probe);

        now.set(START.plusSeconds(1));
        monitors.resume(owner, paused);
        assertThat(due(paused)).isEqualTo(now.get());
        checks.checkNextDue();
        assertThat(count(paused)).isEqualTo(1);
        assertThat(due(paused)).isEqualTo(now.get().plusSeconds(180));
        assertThat(count(deleted)).isZero();
    }

    @Test
    void skipsAnActiveLeaseAndReclaimsItAfterRestartAtExpiry() throws Exception {
        UUID monitor = monitor("restart", 60, START);
        var original = new TransactionTemplate(txManager).execute(status -> claims.claim(owner, monitor)).orElseThrow();
        var restartedWorkers = new MonitorWorkerPool(checks);
        try {
            var restarted = new MonitorScheduler(checks, restartedWorkers);
            now.set(START.plusSeconds(29));
            restarted.tick();
            verifyNoInteractions(probe);
            assertThat(count(monitor)).isZero();

            now.set(START.plusSeconds(30));
            restarted.tick();
            awaitCount(monitor, 1);
            restarted.tick();
            verify(probe).execute(original.url(), original.expectedStatus());
            assertThat(count(monitor)).isEqualTo(1);
            assertThat(due(monitor)).isEqualTo(START.plusSeconds(90));
        } finally {
            restartedWorkers.shutdown();
        }
    }

    @Test
    void continuesWhenAProbeThrowsAndSkipsItsOutstandingLease() throws Exception {
        UUID broken = monitor("broken", 60, START.minusSeconds(2));
        UUID healthy = monitor("healthy", 60, START);
        var failure = new CountDownLatch(1);
        when(probe.execute(url("broken"), 204)).thenAnswer(call -> {
            failure.countDown();
            throw new IllegalStateException("fixture failure");
        });

        scheduler.tick();
        assertThat(failure.await(10, TimeUnit.SECONDS)).isTrue();
        awaitCount(healthy, 1);
        scheduler.tick();
        assertThat(count(broken)).isZero();
        assertThat(count(healthy)).isEqualTo(1);
    }

    @Test
    void skipsLockedRowsWhenAnotherTransactionIsClaiming() throws Exception {
        UUID locked = monitor("locked", 60, START.minusSeconds(2));
        UUID available = monitor("available", 60, START);
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var query = connection.prepareStatement("select id from monitor where id=? for update")) {
                query.setObject(1, locked);
                try (var rows = query.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    checks.checkNextDue();
                    assertThat(count(available)).isEqualTo(1);
                    assertThat(count(locked)).isZero();
                }
            } finally {
                connection.rollback();
            }
        }
        checks.checkNextDue();
        assertThat(count(locked)).isEqualTo(1);
    }

    @Test
    void preventsOverlapsEvenIfAnEditInvalidatesTheLeaseWhileTheProbeRuns() throws Exception {
        UUID monitor = monitor("overlap", 60, START);
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(probe.execute(url("overlap"), 204)).thenAnswer(call -> {
            running.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return SUCCESS;
        }).thenReturn(SUCCESS);

        try (var workers = Executors.newSingleThreadExecutor()) {
            var first = workers.submit(() -> checks.checkNextDue());
            try {
                assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(checks.checkNextDue()).isEmpty();
                var edit = new UpdateMonitorRequest();
                edit.setIntervalSeconds(180);
                monitors.update(owner, monitor, edit);
                assertThat(checks.checkNextDue()).isEmpty();
                assertThat(count(monitor)).isZero();
                verify(probe).execute(url("overlap"), 204);
            } finally {
                release.countDown();
            }
            assertThat(first.get(10, TimeUnit.SECONDS)).isEmpty();
        }

        checks.checkNextDue();
        assertThat(count(monitor)).isEqualTo(1);
        assertThat(due(monitor)).isEqualTo(START.plusSeconds(180));
    }

    private UUID monitor(String name, int interval, Instant due) throws Exception {
        UUID id = UUID.randomUUID();
        db.update("""
                insert into monitor(id,owner_id,name,url,interval_seconds,expected_status,next_due_at)
                values (?,?,?,?,?,204,?)
                """, id, owner.id(), name, url(name), interval, utc(due));
        when(probe.execute(url(name), 204)).thenReturn(SUCCESS);
        return id;
    }

    private long count(UUID id) {
        return db.queryForObject("select count(*) from check_result where monitor_id=?", Long.class, id);
    }

    private void awaitCount(UUID id, long expected) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (count(id) < expected && System.nanoTime() < end) {
            Thread.sleep(20);
        }
        assertThat(count(id)).isEqualTo(expected);
    }

    private Instant due(UUID id) {
        return db.queryForObject("select next_due_at from monitor where id=?", OffsetDateTime.class, id).toInstant();
    }

    private static OffsetDateTime utc(Instant time) {
        return OffsetDateTime.ofInstant(time, ZoneOffset.UTC);
    }

    private static String url(String name) {
        return "https://" + name + ".example.invalid/";
    }
}
