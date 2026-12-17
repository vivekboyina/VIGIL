package com.vigil.notifications;

import com.vigil.checking.FailureReason;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
class NotificationDeliveryStore {
    private static final int MAX_ATTEMPTS = 5;
    private static final List<Duration> BACKOFF = List.of(
            Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofMinutes(60));
    private static final Duration LEASE = Duration.ofMinutes(1);

    record Claim(UUID id, UUID token, int attempt, NotificationKind kind, String recipient,
                 String monitorName, Instant openedAt, Instant recoveredAt, FailureReason reason) {
        @Override
        public String toString() {
            return "Notification claim " + id + ", attempt " + attempt;
        }
    }

    private record Candidate(UUID id, int attempts, NotificationKind kind, String recipient,
                             String monitorName, Instant openedAt, Instant recoveredAt, FailureReason reason) {}

    // The short transaction reserves a row. The session lock outlives it and guards the live SMTP operation.
    Claim claim(Connection connection, Instant now) throws SQLException {
        try {
            if (!connection.getAutoCommit()) {
                throw new SQLException("Notification delivery requires an auto-commit connection.");
            }
            connection.setAutoCommit(false);
            Claim claim = reserve(connection, now);
            connection.commit();
            connection.setAutoCommit(true);
            return claim;
        } catch (SQLException | RuntimeException failure) {
            abort(connection, failure);
            throw failure;
        }
    }

    private Claim reserve(Connection connection, Instant now) throws SQLException {
        for (Candidate event : candidates(connection, now)) {
            if (!lock(connection, event.id(), "pg_try_advisory_lock")) {
                continue;
            }
            if (event.attempts() >= MAX_ATTEMPTS) {
                expire(connection, event.id());
                unlock(connection, event.id());
                continue;
            }
            UUID token = UUID.randomUUID();
            try (var update = connection.prepareStatement("""
                    update notification_event
                    set state = 'SENDING', attempts = attempts + 1, lease_token = ?, lease_expires_at = ?
                    where id = ?
                    """)) {
                update.setObject(1, token);
                update.setObject(2, timestamp(now.plus(LEASE)));
                update.setObject(3, event.id());
                update.executeUpdate();
            }
            return new Claim(event.id(), token, event.attempts() + 1, event.kind(), event.recipient(),
                    event.monitorName(), event.openedAt(), event.recoveredAt(), event.reason());
        }
        return null;
    }

    private List<Candidate> candidates(Connection connection, Instant now) throws SQLException {
        try (var query = connection.prepareStatement("""
                select e.id, e.attempts, e.kind, e.recipient, m.name, i.opened_at, i.recovered_at, i.opening_reason
                from notification_event e
                join incident i on i.id = e.incident_id
                join monitor m on m.id = i.monitor_id
                where (e.state = 'PENDING' and e.available_at <= ?)
                   or (e.state = 'SENDING' and e.lease_expires_at <= ?)
                order by case when e.state = 'SENDING' then e.lease_expires_at else e.available_at end, e.id
                limit 16 for update of e skip locked
                """)) {
            query.setObject(1, timestamp(now));
            query.setObject(2, timestamp(now));
            try (var rows = query.executeQuery()) {
                var events = new ArrayList<Candidate>();
                while (rows.next()) {
                    events.add(new Candidate(rows.getObject("id", UUID.class), rows.getInt("attempts"),
                            NotificationKind.valueOf(rows.getString("kind")), rows.getString("recipient"),
                            rows.getString("name"), instant(rows, "opened_at"), instant(rows, "recovered_at"),
                            FailureReason.valueOf(rows.getString("opening_reason"))));
                }
                return events;
            }
        }
    }

    private void expire(Connection connection, UUID id) throws SQLException {
        try (var update = connection.prepareStatement("""
                update notification_event set state = 'FAILED', lease_token = null, lease_expires_at = null
                where id = ?
                """)) {
            update.setObject(1, id);
            update.executeUpdate();
        }
    }

    void complete(Connection connection, Claim claim, Instant now, boolean delivered) throws SQLException {
        NotificationState state = NotificationState.SENT;
        Instant available = now;
        if (!delivered) {
            state = claim.attempt() >= MAX_ATTEMPTS ? NotificationState.FAILED : NotificationState.PENDING;
            if (state == NotificationState.PENDING) {
                available = now.plus(BACKOFF.get(claim.attempt() - 1));
            }
        }
        try (var update = connection.prepareStatement("""
                update notification_event
                set state = ?, available_at = ?, sent_at = ?, lease_token = null, lease_expires_at = null
                where id = ? and state = 'SENDING' and lease_token = ?
                """)) {
            update.setString(1, state.name());
            update.setObject(2, timestamp(available));
            update.setObject(3, delivered ? timestamp(now) : null);
            update.setObject(4, claim.id());
            update.setObject(5, claim.token());
            update.executeUpdate();
        }
    }

    void unlock(Connection connection, UUID id) throws SQLException {
        try {
            if (!lock(connection, id, "pg_advisory_unlock")) {
                throw new SQLException("The notification session lock was lost.");
            }
        } catch (SQLException failure) {
            abort(connection, failure);
            throw failure;
        }
    }

    private boolean lock(Connection connection, UUID id, String function) throws SQLException {
        // PostgreSQL keeps the two-integer namespace distinct from the monitor's bigint locks.
        long key = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        try (var query = connection.prepareStatement("select " + function + "(?, ?)")) {
            query.setInt(1, (int) (key >>> 32));
            query.setInt(2, (int) key);
            try (var result = query.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    private static void abort(Connection connection, Exception failure) {
        // JDBC pool close alone can leave a PostgreSQL session lock behind.
        try {
            connection.abort(Runnable::run);
        } catch (SQLException abortFailure) {
            failure.addSuppressed(abortFailure);
        }
    }

    private static Instant instant(ResultSet rows, String column) throws SQLException {
        OffsetDateTime value = rows.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
