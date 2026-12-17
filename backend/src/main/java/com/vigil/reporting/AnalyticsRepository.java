package com.vigil.reporting;

import com.vigil.reporting.api.DashboardResponse;
import com.vigil.reporting.api.TimeWindow;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class AnalyticsRepository {
    static final String AGGREGATES = """
            with observations as (
                select date_bin(interval '1 hour', c.completed_at, cast(:from as timestamptz)) as bucket_start,
                       c.outcome, c.duration_ms
                from monitor m
                join check_result c on c.monitor_id = m.id
                where m.owner_id = :ownerId and c.completed_at >= :from and c.completed_at < :to
                %s
            )
            select bucket_start, count(*) as total_checks,
                   count(*) filter (where outcome = 'UP') as up_checks,
                   round(100.0 * count(*) filter (where outcome = 'UP') / nullif(count(*), 0), 2) as uptime,
                   round(avg(duration_ms), 2) as avg_duration,
                   min(duration_ms) as min_duration, max(duration_ms) as max_duration,
                   round(cast(percentile_cont(0.95) within group (order by duration_ms) as numeric), 2) as p95_duration
            from observations
            group by grouping sets ((), (bucket_start))
            """;
    private static final String ACCOUNT_AGGREGATES = AGGREGATES.formatted("");
    private static final String MONITOR_AGGREGATES = AGGREGATES.formatted("and m.id = :monitorId");
    private static final String DASHBOARD_COUNTS = """
            select count(*) filter (where m.enabled and m.latest_outcome is null) as unknown_count,
                   count(*) filter (where m.enabled and m.latest_outcome = 'UP') as up_count,
                   count(*) filter (where m.enabled and m.latest_outcome = 'DOWN') as down_count,
                   count(*) filter (where not m.enabled) as paused_count,
                   (select count(*) from incident i join monitor owned on owned.id = i.monitor_id
                    where owned.owner_id = :ownerId and i.recovered_at is null) as open_incident_count
            from monitor m where m.owner_id = :ownerId
            """;

    private final NamedParameterJdbcTemplate jdbc;

    AnalyticsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Aggregate> aggregate(UUID owner, UUID monitor, TimeWindow window) {
        var params = new MapSqlParameterSource().addValue("ownerId", owner)
                .addValue("from", utc(PostgresTime.ceilToMicros(window.from())))
                .addValue("to", utc(PostgresTime.ceilToMicros(window.to())));
        if (monitor != null) {
            params.addValue("monitorId", monitor);
        }
        return jdbc.query(monitor == null ? ACCOUNT_AGGREGATES : MONITOR_AGGREGATES, params, (row, index) -> {
            var bucketStart = row.getObject("bucket_start", OffsetDateTime.class);
            return new Aggregate(bucketStart == null ? null : bucketStart.toInstant(), row.getLong("total_checks"),
                    row.getLong("up_checks"), row.getBigDecimal("uptime"), row.getBigDecimal("avg_duration"),
                    row.getObject("min_duration", Long.class), row.getObject("max_duration", Long.class),
                    row.getBigDecimal("p95_duration"));
        });
    }

    DashboardCounts counts(UUID owner) {
        return jdbc.queryForObject(DASHBOARD_COUNTS, new MapSqlParameterSource("ownerId", owner), (row, index) ->
                new DashboardCounts(new DashboardResponse.Counts(row.getLong("unknown_count"), row.getLong("up_count"),
                        row.getLong("down_count"), row.getLong("paused_count")), row.getLong("open_incident_count")));
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    record Aggregate(Instant bucketStart, long total, long up, BigDecimal uptime, BigDecimal avg,
                     Long min, Long max, BigDecimal p95) {
        static final Aggregate EMPTY = new Aggregate(null, 0, 0, null, null, null, null, null);
    }

    record DashboardCounts(DashboardResponse.Counts monitors, long openIncidents) {}
}
