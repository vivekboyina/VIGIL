package com.vigil;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vigil.checking.CheckOutcome;
import com.vigil.checking.CheckResult;
import com.vigil.checking.CheckResultRepository;
import com.vigil.checking.FailureReason;
import com.vigil.identity.AppUser;
import com.vigil.identity.AppUserRepository;
import com.vigil.identity.security.SecurityTestSupport;
import com.vigil.incidents.Incident;
import com.vigil.incidents.IncidentRepository;
import com.vigil.monitors.Monitor;
import com.vigil.monitors.MonitorRepository;
import com.vigil.monitors.MonitorState;
import com.vigil.notifications.NotificationEvent;
import com.vigil.notifications.NotificationEventRepository;
import com.vigil.notifications.NotificationKind;
import com.vigil.notifications.NotificationState;
import jakarta.persistence.EntityManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Transactional
class PostgresRepositoryIT extends SecurityTestSupport {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final PageRequest PAGE = PageRequest.of(0, 10);
    private final AppUserRepository users;
    private final MonitorRepository monitors;
    private final CheckResultRepository checks;
    private final IncidentRepository incidents;
    private final NotificationEventRepository events;
    private final EntityManager em;
    private final JdbcTemplate sql;
    private final ObjectMapper json;
    private AppUser owner;
    private Monitor monitor;
    private Incident incident;
    private NotificationEvent event;

    @Autowired
    PostgresRepositoryIT(AppUserRepository users, MonitorRepository monitors, CheckResultRepository checks,
                         IncidentRepository incidents, NotificationEventRepository events, EntityManager em,
                         JdbcTemplate sql, ObjectMapper json) {
        this.users = users;
        this.monitors = monitors;
        this.checks = checks;
        this.incidents = incidents;
        this.events = events;
        this.em = em;
        this.sql = sql;
        this.json = json;
    }

    @BeforeEach
    void persistGraph() {
        owner = users.save(new AppUser("  " + UUID.randomUUID() + "@EXAMPLE.ORG  ", "test-hash-marker"));
        monitor = monitors.save(new Monitor(owner, "Example", "https://example.org/", 60, 200, true, START));
        checks.save(new CheckResult(monitor, START, START, 0, CheckOutcome.DOWN, null,
                FailureReason.TIMEOUT, 200, monitor.getUrl()));
        incident = incidents.save(new Incident(monitor, START, FailureReason.TIMEOUT));
        event = events.save(new NotificationEvent(incident, NotificationKind.OPENED, owner.getEmail(), START));
        em.flush();
        em.clear();
    }

    @Test
    void roundTripsGraphAndKeepsSecretsOutOfRepresentations() throws Exception {
        AppUser stored = users.findByEmail(owner.getEmail()).orElseThrow();
        assertThat(stored.getEmail()).endsWith("@example.org");
        assertThat(stored.getPasswordHash()).isEqualTo("test-hash-marker");
        assertThat(json.writeValueAsString(stored)).doesNotContain("passwordHash", stored.getPasswordHash());
        assertThat(stored.toString()).doesNotContain(stored.getPasswordHash(), stored.getEmail());
        em.clear();

        Monitor found = monitors.findByIdAndOwner_Id(monitor.getId(), owner.getId()).orElseThrow();
        assertThat(Hibernate.isInitialized(found.getOwner())).isFalse();
        assertThat(found.getOwner().getId()).isEqualTo(owner.getId());
        assertThat(found.getState()).isEqualTo(MonitorState.UNKNOWN);
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(found.getUpdatedAt()).isNotNull();
        assertThat(monitors.findByOwner_IdOrderByCreatedAtDescIdDesc(owner.getId(), PAGE).getContent())
                .extracting(Monitor::getId).containsExactly(monitor.getId());
        assertThat(checks.findOwnedHistory(found.getId(), owner.getId(), START, START.plusSeconds(1), PAGE))
                .singleElement().extracting(CheckResult::getFailureReason).isEqualTo(FailureReason.TIMEOUT);
        assertThat(checks.findOwnedHistory(found.getId(), owner.getId(), START.minusSeconds(1), START, PAGE)).isEmpty();
        assertThat(incidents.findByMonitor_IdAndMonitor_Owner_IdAndRecoveredAtIsNull(found.getId(), owner.getId()))
                .get().extracting(Incident::getId).isEqualTo(incident.getId());
        assertThat(events.findByIncident_IdAndIncident_Monitor_Owner_IdAndKind(incident.getId(), owner.getId(),
                NotificationKind.OPENED)).get().extracting(NotificationEvent::getState).isEqualTo(NotificationState.PENDING);
    }

    @Test
    void foreignOwnerCannotReadOrDeleteGraph() {
        UUID other = users.save(new AppUser(UUID.randomUUID() + "@example.org", "second-test-hash")).getId();
        assertThat(monitors.findByOwner_IdOrderByCreatedAtDescIdDesc(other, PAGE)).isEmpty();
        assertThat(monitors.findByIdAndOwner_Id(monitor.getId(), other)).isEmpty();
        assertThat(checks.findOwnedHistory(monitor.getId(), other, START, START.plusSeconds(1), PAGE)).isEmpty();
        assertThat(incidents.findByMonitor_IdAndMonitor_Owner_IdOrderByOpenedAtDescIdDesc(monitor.getId(), other, PAGE))
                .isEmpty();
        assertThat(incidents.findByMonitor_IdAndMonitor_Owner_IdAndRecoveredAtIsNull(monitor.getId(), other)).isEmpty();
        assertThat(events.findByIncident_IdAndIncident_Monitor_Owner_IdAndKind(incident.getId(), other,
                NotificationKind.OPENED)).isEmpty();
        assertThat(monitors.deleteOwned(monitor.getId(), other)).isZero();
        assertThat(monitors.deleteOwned(monitor.getId(), owner.getId())).isOne();
        assertThat(em.find(NotificationEvent.class, event.getId())).isNull();
        assertThat(em.find(Incident.class, incident.getId())).isNull();
        assertThat(sql.queryForObject("select count(*) from check_result where monitor_id=?", Long.class,
                monitor.getId())).isZero();
        assertThat(em.find(AppUser.class, owner.getId())).isNotNull();
    }

    @Test
    void recoveryAllowsAnotherOpenIncident() {
        sql.update("update incident set recovered_at = opened_at where id = ?", incident.getId());
        Incident next = incidents.save(new Incident(em.getReference(Monitor.class, monitor.getId()),
                START.plusSeconds(60), FailureReason.CONNECTION_ERROR));
        em.flush();
        assertThat(incidents.findByMonitor_IdAndMonitor_Owner_IdOrderByOpenedAtDescIdDesc(
                monitor.getId(), owner.getId(), PAGE)).extracting(Incident::getId)
                .containsExactly(next.getId(), incident.getId());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "23505 | insert into app_user select gen_random_uuid(),email,password_hash,created_at from app_user where id=?",
        "23505 | insert into incident select gen_random_uuid(),monitor_id,opened_at,null,opening_reason from incident where monitor_id=?",
        "23505 | insert into notification_event (id,incident_id,kind,recipient,state,available_at) select gen_random_uuid(),incident_id,kind,recipient,state,available_at from notification_event where id=?",
        "23503 | update monitor set owner_id=gen_random_uuid() where id=?",
        "23514 | update monitor set interval_seconds=59 where id=?",
        "23514 | update monitor set claim_token=gen_random_uuid() where id=?",
        "23514 | update check_result set outcome='UP' where monitor_id=?",
        "23514 | update notification_event set state='SENT' where id=?"
    })
    void rejectsInvalidRows(String sqlState, String statement) {
        UUID target = monitor.getId();
        if (statement.contains("app_user")) {
            target = owner.getId();
        } else if (statement.contains("notification_event")) {
            target = event.getId();
        }
        UUID id = target;
        var error = assertThrows(DataIntegrityViolationException.class, () -> sql.update(statement, id));
        assertThat(error.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                cause -> assertThat(cause.getSQLState()).isEqualTo(sqlState));
    }
}
