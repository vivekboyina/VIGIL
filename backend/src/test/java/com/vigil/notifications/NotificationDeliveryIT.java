package com.vigil.notifications;

import com.vigil.checking.HealthCheckService;
import com.vigil.identity.security.CurrentUser;
import com.vigil.identity.security.SecurityTestSupport;
import jakarta.mail.Part;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "vigil.notifications.mode=smtp", "vigil.notifications.from=vigil-fixture@example.org",
        "spring.mail.host=127.0.0.1", "spring.mail.username=", "spring.mail.password=",
        "spring.mail.properties[mail.smtp.auth]=false",
        "spring.mail.properties[mail.smtp.starttls.enable]=false",
        "spring.mail.properties[mail.smtp.starttls.required]=false",
        "spring.mail.properties[mail.smtp.timeout]=15000",
        "vigil.probes.socks-port=0"
})
@ExtendWith(OutputCaptureExtension.class)
class NotificationDeliveryIT extends SecurityTestSupport {
    private static final Instant START = Instant.parse("2026-01-08T10:00:00Z");
    private static final String SECRET_URL = "https://status.example.invalid/?auth=private-target-value";
    private static final LoopbackSmtpFixture SMTP = relay();

    @DynamicPropertySource
    static void smtpPort(DynamicPropertyRegistry registry) {
        registry.add("spring.mail.port", SMTP::port);
    }

    @Autowired private JdbcTemplate db;
    @Autowired private DataSource dataSource;
    @Autowired private NotificationDeliveryStore store;
    @Autowired private NotificationProcessor processor;
    @Autowired private HealthCheckService monitoring;
    @Autowired private MailProperties mailProperties;
    @Autowired private ObjectProvider<JavaMailSender> senders;
    @MockitoBean private Clock clock;
    @MockitoBean private NotificationWorker automaticWorker;
    private final AtomicReference<Instant> now = new AtomicReference<>();
    private UUID owner;
    private UUID monitor;
    private String email;

    @BeforeEach
    void prepare() {
        SMTP.reset();
        now.set(START);
        when(clock.instant()).thenAnswer(call -> now.get());
        owner = UUID.randomUUID();
        monitor = UUID.randomUUID();
        email = owner + "@example.org";
        db.update("insert into app_user (id,email,password_hash) values (?,?,?)", owner, email, "mail-fixture");
        db.update("""
                insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,alerts_enabled,next_due_at)
                values (?,?,'<Status & API>',?,60,204,true,?)
                """, monitor, owner, SECRET_URL, utc(START));
    }

    @AfterEach
    void cleanup() {
        db.update("delete from app_user where id = ?", owner);
        SMTP.reset();
    }

    @AfterAll
    static void closeRelay() throws Exception {
        SMTP.close();
    }

    @Test
    void sendsDowntimeAndRecoveryWithSafeAlternativeMimeParts() throws Exception {
        UUID incident = incident(START.plusSeconds(98));
        UUID down = event(incident, "OPENED", START);
        UUID recovered = event(incident, "RECOVERED", START.plusSeconds(98));
        processor.processOne();
        assertThat(row(down)).containsEntry("state", "SENT").containsEntry("attempts", 1)
                .containsEntry("sent_at", Timestamp.from(START)).containsEntry("lease_token", null);
        assertThat(row(recovered)).containsEntry("state", "PENDING");

        now.set(START.plusSeconds(98));
        processor.processOne();
        processor.processOne();

        assertThat(SMTP.deliveries()).hasSize(2);
        var first = SMTP.deliveries().get(0);
        assertThat(first.recipient()).contains(email);
        assertThat(first.message().getSubject()).isEqualTo("VIGIL | Monitor is down");
        assertThat(first.message().getMessageID()).isEqualTo("<vigil-" + down + "@vigil.invalid>");
        var opening = bodies(first.message());
        assertThat(opening.get("text/plain")).contains("<Status & API>", START.toString(), "timed out");
        assertThat(opening.get("text/html")).contains("&lt;Status &amp; API&gt;").doesNotContain("<Status & API>");
        assertThat(opening.values()).allSatisfy(text -> assertThat(text)
                .doesNotContain(SECRET_URL, "private-target-value", "mail-fixture", email));
        var last = SMTP.deliveries().get(1);
        assertThat(last.message().getSubject()).isEqualTo("VIGIL | Monitor recovered");
        assertThat(bodies(last.message()).get("text/plain"))
                .contains("2026-01-08T10:01:38Z", "Downtime: 98 seconds.");
        assertThat(row(recovered)).containsEntry("state", "SENT").containsEntry("attempts", 1);
    }

    @Test
    void retriesWithDocumentedBackoffAndStopsAfterFiveAttempts(CapturedOutput output) throws Exception {
        UUID id = event(incident(null), "OPENED", START);
        for (int minutes : new int[]{1, 5, 15, 60}) {
            SMTP.reply(LoopbackSmtpFixture.Reply.REJECT);
            processor.processOne();
            Instant due = now.get().plus(Duration.ofMinutes(minutes));
            int attempts = SMTP.deliveries().size();
            assertThat(row(id)).containsEntry("state", "PENDING").containsEntry("attempts", attempts)
                    .containsEntry("available_at", Timestamp.from(due)).containsEntry("lease_token", null);
            now.set(due.minusSeconds(1));
            processor.processOne();
            assertThat(SMTP.deliveries()).hasSize(attempts);
            now.set(due);
        }
        SMTP.reply(LoopbackSmtpFixture.Reply.REJECT);
        processor.processOne();
        now.set(now.get().plus(Duration.ofDays(1)));
        processor.processOne();

        assertThat(row(id)).containsEntry("state", "FAILED").containsEntry("attempts", 5)
                .containsEntry("sent_at", null).containsEntry("lease_expires_at", null);
        assertThat(SMTP.deliveries()).hasSize(5);
        assertThat(output.getAll()).contains("Notification " + id + " attempt 5 failed")
                .doesNotContain("private-relay-detail", email, "private-target-value");
    }

    @Test
    void retriesAnAmbiguousSmtpAcknowledgementWithTheSameMessageId() throws Exception {
        UUID id = event(incident(null), "OPENED", START);
        SMTP.reply(LoopbackSmtpFixture.Reply.LOSE_ACK);
        processor.processOne();
        assertThat(row(id)).containsEntry("state", "PENDING");

        now.set(START.plusSeconds(60));
        processor.processOne();

        assertThat(row(id)).containsEntry("state", "SENT").containsEntry("attempts", 2);
        assertThat(SMTP.deliveries()).hasSize(2);
        assertThat(SMTP.deliveries().get(0).message().getMessageID())
                .isEqualTo(SMTP.deliveries().get(1).message().getMessageID())
                .isEqualTo("<vigil-" + id + "@vigil.invalid>");
    }

    @Test
    void preventsConcurrentDeliveryEvenWhenTheLiveLeaseExpires() throws Exception {
        UUID id = event(incident(null), "OPENED", START);
        try (var threads = Executors.newSingleThreadExecutor(); var pause = SMTP.pauseAfterData()) {
            var firstWorker = threads.submit(() -> {
                processor.processOne();
                return null;
            });
            assertThat(pause.awaitData()).isTrue();
            assertThat(row(id)).containsEntry("state", "SENDING").containsEntry("attempts", 1);
            now.set(START.plusSeconds(60));
            processor.processOne();

            assertThat(SMTP.deliveries()).hasSize(1);
            assertThat(row(id)).containsEntry("state", "SENDING").containsEntry("attempts", 1);
            pause.close();
            firstWorker.get(15, TimeUnit.SECONDS);
        }
        assertThat(row(id)).containsEntry("state", "SENT").containsEntry("attempts", 1);
    }

    @Test
    void recoversAbandonedClaimsAndExhaustsAnAbandonedFinalClaim() throws Exception {
        UUID incident = incident(START);
        UUID recoverable = event(incident, "OPENED", START);
        UUID exhausted = event(incident, "RECOVERED", START);
        abandon(recoverable, 1);
        abandon(exhausted, 5);
        processor.processOne();
        assertThat(SMTP.deliveries()).isEmpty();

        now.set(START.plusSeconds(60));
        processor.processOne();
        processor.processOne();

        assertThat(SMTP.deliveries()).hasSize(1);
        assertThat(row(recoverable)).containsEntry("state", "SENT").containsEntry("attempts", 2);
        assertThat(row(exhausted)).containsEntry("state", "FAILED").containsEntry("attempts", 5)
                .containsEntry("lease_token", null);
    }

    @Test
    void checksContinueWhileTheBackgroundWorkerWaitsOnTheRelay() throws Exception {
        db.update("update monitor set next_due_at = ? where id = ?", utc(START.plusSeconds(3600)), monitor);
        UUID id = event(incident(null), "OPENED", START);
        var worker = new NotificationWorker(processor);
        try (var pause = SMTP.pauseAfterData()) {
            SMTP.reply(LoopbackSmtpFixture.Reply.REJECT);
            worker.start();
            assertThat(pause.awaitData()).isTrue();
            UUID due = UUID.randomUUID();
            db.update("""
                    insert into monitor (id,owner_id,name,url,interval_seconds,expected_status,next_due_at)
                    values (?,?,'Still checking',?,60,204,?)
                    """, due, owner, SECRET_URL, utc(START));
            assertThat(monitoring.checkDue(new CurrentUser(owner), due)).isPresent();
            assertThat(row(id)).containsEntry("state", "SENDING");
            pause.close();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(row(id))
                    .containsEntry("state", "PENDING").containsEntry("attempts", 1));
        } finally {
            worker.stop();
        }
    }

    @Test
    void aMonitorDeletedDuringDeliveryDoesNotLeaveAStaleOutboxRow() throws Exception {
        UUID id = event(incident(null), "OPENED", START);
        try (var threads = Executors.newSingleThreadExecutor(); var pause = SMTP.pauseAfterData()) {
            var delivering = threads.submit(() -> {
                processor.processOne();
                return null;
            });
            assertThat(pause.awaitData()).isTrue();
            assertThat(db.update("delete from monitor where id = ?", monitor)).isEqualTo(1);
            pause.close();
            delivering.get(15, TimeUnit.SECONDS);
        }
        assertThat(db.queryForObject("select count(*) from notification_event where id = ?", Integer.class, id))
                .isZero();
        assertThat(SMTP.deliveries()).hasSize(1);
    }

    @Test
    void offAndIncompleteSmtpLeaveEventsPendingAndMockProcessesWithoutSmtp() throws Exception {
        UUID id = event(incident(null), "OPENED", START);
        processorInMode(NotificationSettings.Mode.OFF).processOne();
        assertThat(row(id)).containsEntry("state", "PENDING").containsEntry("attempts", 0);

        processorInMode(NotificationSettings.Mode.SMTP).processOne();
        assertThat(row(id)).containsEntry("state", "PENDING").containsEntry("attempts", 0);

        processorInMode(NotificationSettings.Mode.MOCK).processOne();
        assertThat(row(id)).containsEntry("state", "SENT").containsEntry("attempts", 1);
        assertThat(SMTP.deliveries()).isEmpty();
    }

    private NotificationProcessor processorInMode(NotificationSettings.Mode mode) {
        var testSettings = new NotificationSettings(mode, "");
        return new NotificationProcessor(dataSource, store,
                new NotificationMailer(testSettings, mailProperties, senders), clock);
    }

    private UUID incident(Instant recovered) {
        UUID id = UUID.randomUUID();
        db.update("""
                insert into incident (id,monitor_id,opened_at,recovered_at,opening_reason)
                values (?,?,?,?,'TIMEOUT')
                """, id, monitor, utc(START), recovered == null ? null : utc(recovered));
        return id;
    }

    private UUID event(UUID incident, String kind, Instant availability) {
        UUID id = UUID.randomUUID();
        db.update("""
                insert into notification_event (id,incident_id,kind,recipient,state,available_at)
                values (?,?,?,?,'PENDING',?)
                """, id, incident, kind, email, utc(availability));
        return id;
    }

    private void abandon(UUID event, int attempts) {
        db.update("""
                update notification_event set state='SENDING', attempts=?, lease_token=?, lease_expires_at=?
                where id=?
                """, attempts, UUID.randomUUID(), utc(START.plusSeconds(60)), event);
    }

    private Map<String, Object> row(UUID id) {
        return db.queryForMap("""
                select state, attempts, available_at, lease_token, lease_expires_at, sent_at
                from notification_event where id=?
                """, id);
    }

    private static Map<String, String> bodies(Part message) throws Exception {
        var types = new HashMap<String, String>();
        var root = (jakarta.mail.Multipart) message.getContent();
        var related = (jakarta.mail.Multipart) root.getBodyPart(0).getContent();
        var alternative = related.getBodyPart(0);
        assertThat(alternative.isMimeType("multipart/alternative")).isTrue();
        var parts = (jakarta.mail.Multipart) alternative.getContent();
        for (int index = 0; index < parts.getCount(); index++) {
            Part part = parts.getBodyPart(index);
            types.put(part.getContentType().split(";", 2)[0], (String) part.getContent());
        }
        return types;
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static LoopbackSmtpFixture relay() {
        try {
            return new LoopbackSmtpFixture();
        } catch (Exception failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }
}
