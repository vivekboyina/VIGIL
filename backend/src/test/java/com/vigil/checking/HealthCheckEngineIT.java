package com.vigil.checking;

import com.vigil.api.error.ResourceNotFoundException;
import com.vigil.identity.security.CurrentUser;
import com.vigil.identity.security.SecurityTestSupport;
import com.vigil.monitors.MonitorService;
import com.vigil.monitors.api.UpdateMonitorRequest;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
class HealthCheckEngineIT extends SecurityTestSupport {
    private static final String TARGET = "http://status.example.invalid/api";
    @Autowired private HealthCheckService checks;
    @Autowired private MonitorService monitorService;
    @Autowired private JdbcTemplate db;
    @Autowired private PlatformTransactionManager txManager;
    @MockitoBean private HttpProbe probe;

    private CurrentUser owner;
    private CurrentUser foreign;
    private UUID monitorId;

    @BeforeEach
    void fixtures() {
        owner = new CurrentUser(UUID.randomUUID());
        foreign = new CurrentUser(UUID.randomUUID());
        for (CurrentUser user : List.of(owner, foreign)) {
            db.update("insert into app_user (id,email,password_hash) values (?,?,?)",
                    user.id(), user.id() + "@example.org", "check-engine-fixture");
        }
        monitorId = UUID.randomUUID();
        db.update("""
                insert into monitor(id,owner_id,name,url,interval_seconds,expected_status,next_due_at)
                values (?,?,'Probe fixture',?,60,204,clock_timestamp())
                """, monitorId, owner.id(), TARGET);
    }

    @AfterEach
    void cleanUp() {
        db.update("delete from app_user where id in (?,?)", owner.id(), foreign.id());
    }

    @ParameterizedTest
    @CsvSource({"204,UP", "503,DOWN"})
    void probesOutsideTheTransactionAndPersistsTheExactStatusAndSnapshot(int responseCode, String outcome) throws Exception {
        try (var relay = new ProbeRelayFixture(0, socket -> {
            ProbeRelayFixture.request(socket.getInputStream());
            ProbeRelayFixture.respond(socket, responseCode, "");
        })) {
            var real = new HttpProbe(relay.port(), Duration.ofSeconds(5),
                    host -> new InetAddress[]{InetAddress.getByAddress(new byte[]{8, 8, 8, 8})});
            when(probe.execute(TARGET, 204)).thenAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                assertThat(db.queryForObject("select claim_token is not null from monitor where id=?", Boolean.class,
                        monitorId)).isTrue();
                return real.execute(TARGET, 204);
            });
            UUID id = checks.checkDue(owner, monitorId).orElseThrow();
            Map<String, Object> row = db.queryForMap("select * from check_result where id=?", id);
            assertThat(row).containsEntry("monitor_id", monitorId).containsEntry("expected_status", 204)
                    .containsEntry("target_url", TARGET).containsEntry("outcome", outcome)
                    .containsEntry("status_code", responseCode)
                    .containsEntry("failure_reason", responseCode == 204 ? null : "STATUS_MISMATCH");
            assertThat((Long) row.get("duration_ms")).isNotNegative();
            assertThat(db.queryForObject("""
                    select latest_outcome = ? and claim_token is null and last_checked_at is not null
                        and next_due_at = last_checked_at + interval '60 seconds'
                    from monitor where id = ?
                    """, Boolean.class, outcome, monitorId)).isTrue();
            assertThat(checks.checkDue(owner, monitorId)).isEmpty();
            assertThat(count()).isEqualTo(1L);
        }
    }

    @Test
    void persistsTransportFailuresWithoutAnHttpStatus() throws Exception {
        when(probe.execute(TARGET, 204)).thenReturn(new ProbeObservation(7, null, FailureReason.DNS_ERROR));
        UUID id = checks.checkDue(owner, monitorId).orElseThrow();
        assertThat(db.queryForMap("select duration_ms,outcome,status_code,failure_reason from check_result where id=?", id))
                .containsEntry("duration_ms", 7L).containsEntry("outcome", "DOWN")
                .containsEntry("status_code", null).containsEntry("failure_reason", "DNS_ERROR");
    }

    @ParameterizedTest
    @ValueSource(strings = {"edit", "pause", "delete", "expire"})
    void discardsResultsAfterClaimInvalidation(String mutation) throws Exception {
        when(probe.execute(TARGET, 204)).thenAnswer(call -> {
            switch (mutation) {
                case "edit" -> {
                    var edit = new UpdateMonitorRequest();
                    edit.setName("Changed");
                    monitorService.update(owner, monitorId, edit);
                }
                case "pause" -> monitorService.pause(owner, monitorId);
                case "delete" -> monitorService.delete(owner, monitorId);
                case "expire" -> db.update("update monitor set claim_expires_at=clock_timestamp() where id=?", monitorId);
                default -> throw new AssertionError(mutation);
            }
            return new ProbeObservation(1, 204, null);
        });
        assertThat(checks.checkDue(owner, monitorId)).isEmpty();
        assertThat(count()).isZero();
    }

    @Test
    void neverProbesForeignPausedClaimedOrMissingMonitors() throws Exception {
        assertThrows(ResourceNotFoundException.class, () -> checks.checkDue(foreign, monitorId));
        assertThrows(ResourceNotFoundException.class, () -> checks.checkDue(owner, UUID.randomUUID()));
        db.update("update monitor set claim_token=?, claim_expires_at=clock_timestamp()+interval '30 seconds' where id=?",
                UUID.randomUUID(), monitorId);
        assertThat(checks.checkDue(owner, monitorId)).isEmpty();
        monitorService.pause(owner, monitorId);
        assertThat(checks.checkDue(owner, monitorId)).isEmpty();
        verifyNoInteractions(probe);
    }

    @Test
    void rejectsCallsFromInsideAnExistingTransaction() {
        new TransactionTemplate(txManager).executeWithoutResult(status ->
                assertThrows(IllegalTransactionStateException.class, () -> checks.checkDue(owner, monitorId)));
        verifyNoInteractions(probe);
    }

    private long count() {
        return db.queryForObject("select count(*) from check_result where monitor_id=?", Long.class, monitorId);
    }
}
