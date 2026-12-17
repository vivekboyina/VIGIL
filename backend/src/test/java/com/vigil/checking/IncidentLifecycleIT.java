package com.vigil.checking;

import com.vigil.identity.security.CurrentUser;
import com.vigil.identity.security.SecurityTestSupport;
import com.vigil.monitors.MonitorProbeClaims;
import com.vigil.monitors.MonitorProbeClaims.Lease;
import com.vigil.monitors.MonitorService;
import com.vigil.monitors.api.UpdateMonitorRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@SpringBootTest
class IncidentLifecycleIT extends SecurityTestSupport {
    private static final Instant START = Instant.parse("2026-01-03T10:30:00Z");
    private static final String TARGET = "https://status.example.invalid/";
    private static final ProbeObservation DOWN = new ProbeObservation(110, null, FailureReason.TIMEOUT);
    private static final ProbeObservation UP = new ProbeObservation(30, 204, null);
    private final AtomicReference<Instant> now = new AtomicReference<>();
    @Autowired private JdbcTemplate db;
    @Autowired private MonitorService monitors;
    @Autowired private MonitorProbeClaims claims;
    @Autowired private HealthCheckService engine;
    @Autowired private CheckCompletion completion;
    @Autowired private PlatformTransactionManager txManager;
    @MockitoBean private Clock clock;
    @MockitoBean private HttpProbe probe;
    private CurrentUser owner;
    private UUID monitor;
    private String email;

    @BeforeEach
    void fixtures() {
        now.set(START);
        when(clock.instant()).thenAnswer(call -> now.get());
        owner = new CurrentUser(UUID.randomUUID());
        email = owner.id() + "@example.org";
        db.update("insert into app_user (id,email,password_hash) values (?,?,?)",
                owner.id(), email, "incident-fixture");
        monitor = UUID.randomUUID();
        db.update("""
                insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,alerts_enabled,next_due_at)
                values (?,?,'Incident fixture',?,60,204,true,?)
                """, monitor, owner.id(), TARGET, utc(START));
    }

    @AfterEach
    void cleanUp() {
        db.update("delete from app_user where id=?", owner.id());
    }

    @Test
    void opensOnFirstDownRetainsFirstReasonAndRecoversOnFirstUpAfterPause() throws Exception {
        run(DOWN);
        UUID incident = activeIncident();
        assertThat(db.queryForMap("select opening_reason, recovered_at from incident where id=?", incident))
                .containsEntry("opening_reason", "TIMEOUT").containsEntry("recovered_at", null);
        assertThat(time("select opened_at from incident where id=?", incident)).isEqualTo(START);
        assertPending(incident, "OPENED", START);

        now.set(START.plusSeconds(60));
        run(new ProbeObservation(90, 503, FailureReason.STATUS_MISMATCH));
        assertThat(activeIncident()).isEqualTo(incident);
        assertThat(eventKinds(incident)).containsExactly("OPENED");

        monitors.pause(owner, monitor);
        var patch = new UpdateMonitorRequest();
        patch.setIntervalSeconds(120);
        monitors.update(owner, monitor, patch);
        now.set(START.plusSeconds(150));
        assertThat(engine.checkDue(owner, monitor)).isEmpty();
        assertThat(activeIncident()).isEqualTo(incident);
        monitors.resume(owner, monitor);
        run(UP);
        assertThat(time("select recovered_at from incident where id=?", incident)).isEqualTo(now.get());
        assertPending(incident, "RECOVERED", now.get());

        now.set(START.plusSeconds(270));
        run(UP);
        assertThat(checkCount()).isEqualTo(4);
        assertThat(incidentCount()).isEqualTo(1);
        assertThat(eventKinds(incident)).containsExactly("OPENED", "RECOVERED");
        assertThat(db.queryForObject("select opening_reason from incident where id=?", String.class, incident))
                .isEqualTo("TIMEOUT");
    }

    @Test
    void evaluatesAlertPreferenceAtEachTransitionWithoutRetroactiveEvents() throws Exception {
        var off = new UpdateMonitorRequest();
        off.setAlertsEnabled(false);
        monitors.update(owner, monitor, off);
        run(DOWN);
        UUID incident = activeIncident();
        assertThat(eventKinds(incident)).isEmpty();

        now.set(START.plusSeconds(60));
        var on = new UpdateMonitorRequest();
        on.setAlertsEnabled(true);
        monitors.update(owner, monitor, on);
        run(DOWN);
        assertThat(eventKinds(incident)).isEmpty();

        now.set(START.plusSeconds(120));
        run(UP);
        assertThat(eventKinds(incident)).containsExactly("RECOVERED");
        assertPending(incident, "RECOVERED", now.get());
    }

    @Test
    void concurrentCompletionsAndReplayOfOneLeaseCommitExactlyOnce() throws Exception {
        Lease lease = claim();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var threads = Executors.newFixedThreadPool(2)) {
            var first = threads.submit(() -> race(lease, ready, start));
            var second = threads.submit(() -> race(lease, ready, start));
            try {
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                start.countDown();
            }
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))
                    .stream().filter(Optional::isPresent).count()).isEqualTo(1);
        }
        assertThat(completion.accept(lease, UP)).isEmpty();
        assertThat(checkCount()).isEqualTo(1);
        assertThat(incidentCount()).isEqualTo(1);
        assertThat(eventKinds(activeIncident())).containsExactly("OPENED");
    }

    @Test
    void expiredWorkerCannotRecoverAnIncidentOpenedByTheReplacement() {
        Lease expired = claim();
        now.set(START.plusSeconds(30));
        Lease replacement = claim();
        assertThat(completion.accept(replacement, DOWN)).isPresent();
        assertThat(completion.accept(expired, UP)).isEmpty();
        assertThat(checkCount()).isEqualTo(1);
        assertThat(eventKinds(activeIncident())).containsExactly("OPENED");
    }

    @Test
    void databaseOutboxConflictRollsBackCheckMonitorAndRecoveryTogether() {
        assertThat(completion.accept(claim(), DOWN)).isPresent();
        UUID incident = activeIncident();
        now.set(START.plusSeconds(60));
        Lease recovery = claim();
        UUID conflictingEvent = UUID.randomUUID();
        db.update("""
                insert into notification_event (id,incident_id,kind,recipient,state,available_at)
                values (?,?,'RECOVERED',?,'PENDING',?)
                """, conflictingEvent, incident, email, utc(now.get()));

        assertThrows(DataIntegrityViolationException.class, () -> completion.accept(recovery, UP));
        assertThat(checkCount()).isEqualTo(1);
        assertThat(incidentCount()).isEqualTo(1);
        assertThat(activeIncident()).isEqualTo(incident);
        assertThat(db.queryForMap("select latest_outcome,claim_token from monitor where id=?", monitor))
                .containsEntry("latest_outcome", "DOWN").containsEntry("claim_token", recovery.token());
        assertThat(time("select last_checked_at from monitor where id=?", monitor)).isEqualTo(START);
        assertThat(eventKinds(incident)).containsExactly("OPENED", "RECOVERED");

        db.update("delete from notification_event where id=?", conflictingEvent);
        assertThat(completion.accept(recovery, UP)).isPresent();
        assertThat(time("select recovered_at from incident where id=?", incident)).isEqualTo(now.get());
        assertPending(incident, "RECOVERED", now.get());
        assertThat(checkCount()).isEqualTo(2);
    }

    @Test
    void pauseEditAndDeleteFenceStaleResultsAndDeletionCascades() {
        assertThat(completion.accept(claim(), DOWN)).isPresent();
        UUID incident = activeIncident();
        now.set(START.plusSeconds(60));
        Lease beforePause = claim();
        monitors.pause(owner, monitor);
        assertThat(completion.accept(beforePause, UP)).isEmpty();
        monitors.resume(owner, monitor);
        Lease beforeEdit = claim();
        var patch = new UpdateMonitorRequest();
        patch.setName("New fixture");
        monitors.update(owner, monitor, patch);
        assertThat(completion.accept(beforeEdit, UP)).isEmpty();
        assertThat(activeIncident()).isEqualTo(incident);
        assertThat(eventKinds(incident)).containsExactly("OPENED");

        Lease beforeDelete = claim();
        monitors.delete(owner, monitor);
        assertThat(completion.accept(beforeDelete, DOWN)).isEmpty();
        assertThat(checkCount()).isZero();
        assertThat(incidentCount()).isZero();
        assertThat(eventKinds(incident)).isEmpty();
    }

    private void run(ProbeObservation observation) throws Exception {
        when(probe.execute(TARGET, 204)).thenReturn(observation);
        assertThat(engine.checkDue(owner, monitor)).isPresent();
    }

    private Optional<UUID> race(Lease lease, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent fixture could not start.");
        }
        return completion.accept(lease, DOWN);
    }

    private Lease claim() {
        return new TransactionTemplate(txManager).execute(status -> claims.claim(owner, monitor)).orElseThrow();
    }

    private UUID activeIncident() {
        return db.queryForObject("select id from incident where monitor_id=? and recovered_at is null", UUID.class, monitor);
    }

    private List<String> eventKinds(UUID incident) {
        return db.queryForList("select kind from notification_event where incident_id=? order by kind", String.class, incident);
    }

    private void assertPending(UUID incident, String kind, Instant availableAt) {
        assertThat(db.queryForMap("""
                select recipient, state, attempts, sent_at from notification_event where incident_id=? and kind=?
                """, incident, kind)).containsEntry("recipient", email).containsEntry("state", "PENDING")
                .containsEntry("attempts", 0).containsEntry("sent_at", null);
        assertThat(db.queryForObject("select available_at from notification_event where incident_id=? and kind=?",
                OffsetDateTime.class, incident, kind).toInstant()).isEqualTo(availableAt);
    }

    private long checkCount() {
        return db.queryForObject("select count(*) from check_result where monitor_id=?", Long.class, monitor);
    }

    private long incidentCount() {
        return db.queryForObject("select count(*) from incident where monitor_id=?", Long.class, monitor);
    }

    private Instant time(String query, UUID id) {
        return db.queryForObject(query, OffsetDateTime.class, id).toInstant();
    }

    private static OffsetDateTime utc(Instant time) {
        return time.atOffset(ZoneOffset.UTC);
    }
}
