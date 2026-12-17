package com.vigil.notifications;

import java.sql.SQLException;
import java.time.Clock;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

@Service
class NotificationProcessor {
    private static final Logger log = LoggerFactory.getLogger(NotificationProcessor.class);

    private final DataSource dataSource;
    private final NotificationDeliveryStore store;
    private final NotificationMailer mailer;
    private final Clock clock;

    NotificationProcessor(DataSource dataSource, NotificationDeliveryStore store, NotificationMailer mailer, Clock clock) {
        this.dataSource = dataSource;
        this.store = store;
        this.mailer = mailer;
        this.clock = clock;
    }

    boolean enabled() {
        return mailer.enabled();
    }

    void processOne() throws SQLException {
        if (!enabled()) {
            return;
        }
        var now = clock.instant();
        try (var connection = dataSource.getConnection()) {
            var claim = store.claim(connection, now);
            if (claim == null) {
                return;
            }
            try {
                boolean delivered = send(claim);
                // If acknowledgement fails, leave the lease for recovery. SMTP may have accepted the email.
                store.complete(connection, claim, clock.instant(), delivered);
            } finally {
                store.unlock(connection, claim.id());
            }
        }
    }

    private boolean send(NotificationDeliveryStore.Claim claim) {
        try {
            mailer.send(claim);
            return true;
        } catch (MailException failure) {
            // Mail exception messages can include envelope addresses or raw relay responses.
            log.warn("Notification {} attempt {} failed ({})",
                    claim.id(), claim.attempt(), failure.getClass().getSimpleName());
            return false;
        }
    }
}
