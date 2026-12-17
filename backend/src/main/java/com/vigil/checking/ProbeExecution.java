package com.vigil.checking;

import com.vigil.monitors.MonitorProbeClaims.Lease;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Component;

@Component
class ProbeExecution {
    private final DataSource dataSource;
    private final Clock clock;
    private final HttpProbe probe;

    ProbeExecution(DataSource dataSource, Clock clock, HttpProbe probe) {
        this.dataSource = dataSource;
        this.clock = clock;
        this.probe = probe;
    }

    Optional<ProbeObservation> execute(Lease lease) throws InterruptedException {
        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        long key = monitorKey(lease.monitorId());

        // A session lock survives the end of its acquisition statement. It protects
        // the live probe even if a management operation clears the persisted lease.
        try (Connection connection = dataSource.getConnection()) {
            if (!connection.getAutoCommit()) {
                throw new SQLException("Probe session locks require an auto-commit connection.");
            }
            if (!tryLock(connection, key, lease, now)) {
                return Optional.empty();
            }
            try {
                return Optional.of(probe.execute(lease.url(), lease.expectedStatus()));
            } finally {
                unlock(connection, key);
            }
        } catch (SQLException ex) {
            throw new DataAccessResourceFailureException("Could not manage the probe execution lock.", ex);
        }
    }

    private static long monitorKey(UUID id) {
        return id.getMostSignificantBits() ^ id.getLeastSignificantBits();
    }

    private static boolean tryLock(Connection connection, long key, Lease lease, OffsetDateTime now)
            throws SQLException {
        try (var query = connection.prepareStatement("""
                select pg_try_advisory_lock(?)
                where exists (
                    select 1 from monitor
                    where id = ? and owner_id = ? and enabled and claim_token = ? and claim_expires_at > ?
                )
                """)) {
            query.setLong(1, key);
            query.setObject(2, lease.monitorId());
            query.setObject(3, lease.ownerId());
            query.setObject(4, lease.token());
            query.setObject(5, now);
            try (var result = query.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        } catch (SQLException ex) {
            abort(connection, ex);
            throw ex;
        }
    }

    private static void unlock(Connection connection, long key) throws SQLException {
        try (var query = connection.prepareStatement("select pg_advisory_unlock(?)")) {
            query.setLong(1, key);
            query.execute();
        } catch (SQLException ex) {
            abort(connection, ex);
            throw ex;
        }
    }

    private static void abort(Connection connection, SQLException failure) {
        // Closing a pooled connection alone does not release PostgreSQL session locks.
        try {
            connection.abort(Runnable::run);
        } catch (SQLException abortFailure) {
            failure.addSuppressed(abortFailure);
        }
    }
}
