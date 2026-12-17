package com.vigil.reporting;

import com.vigil.api.PageRequestDto;
import com.vigil.api.PageResponse;
import com.vigil.api.error.InvalidRequestException;
import com.vigil.api.error.ResourceNotFoundException;
import com.vigil.checking.CheckResult;
import com.vigil.checking.CheckResultRepository;
import com.vigil.checking.api.CheckResponse;
import com.vigil.identity.security.CurrentUser;
import com.vigil.monitors.MonitorRepository;
import com.vigil.reporting.AnalyticsRepository.Aggregate;
import com.vigil.reporting.api.AnalyticsResponse;
import com.vigil.reporting.api.DashboardResponse;
import com.vigil.reporting.api.TimeWindow;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ReportingService {
    private final MonitorRepository monitors;
    private final CheckResultRepository checks;
    private final AnalyticsRepository analytics;
    private final HistoryCursor cursors;
    private final Clock clock;

    ReportingService(MonitorRepository monitors, CheckResultRepository checks, AnalyticsRepository analytics,
                     HistoryCursor cursors, Clock clock) {
        this.monitors = monitors;
        this.checks = checks;
        this.analytics = analytics;
        this.cursors = cursors;
        this.clock = clock;
    }

    public PageResponse<CheckResponse> history(CurrentUser user, UUID monitor, TimeWindow requested, PageRequestDto page) {
        requireOwned(user, monitor);
        var limit = PageRequest.ofSize(page.limit());
        TimeWindow effective;
        Slice<CheckResult> slice;
        if (page.cursor() == null) {
            effective = resolveWindow(requested);
            slice = checks.findOwnedHistory(monitor, user.id(), PostgresTime.ceilToMicros(effective.from()),
                    PostgresTime.ceilToMicros(effective.to()), limit);
        } else {
            var position = cursors.decode(user.id(), monitor, page.cursor());
            effective = position.window();
            if (requested.from() != null && !requested.equals(effective)) {
                throw new InvalidRequestException();
            }
            slice = checks.findOwnedHistoryBefore(monitor, user.id(), PostgresTime.ceilToMicros(effective.from()),
                    PostgresTime.ceilToMicros(effective.to()), position.completedAt(), position.checkId(), limit);
        }
        String next = null;
        if (slice.hasNext()) {
            var last = slice.getContent().getLast();
            next = cursors.encode(user.id(), monitor, effective, last.getCompletedAt(), last.getId());
        }
        return new PageResponse<>(slice.map(CheckResponse::from).getContent(), next);
    }

    public AnalyticsResponse monitorAnalytics(CurrentUser user, UUID monitor, TimeWindow requested) {
        requireOwned(user, monitor);
        return summarize(user.id(), monitor, resolveWindow(requested));
    }

    public DashboardResponse dashboard(CurrentUser user, TimeWindow requested) {
        Instant asOf = clock.instant();
        var counts = analytics.counts(user.id());
        return new DashboardResponse(asOf, counts.monitors(), counts.openIncidents(),
                summarize(user.id(), null, requested.withDefaultEndingAt(asOf)));
    }

    private void requireOwned(CurrentUser user, UUID monitor) {
        if (!monitors.existsByIdAndOwner_Id(monitor, user.id())) {
            throw new ResourceNotFoundException();
        }
    }

    private TimeWindow resolveWindow(TimeWindow requested) {
        return requested.from() == null ? requested.withDefaultEndingAt(clock.instant()) : requested;
    }

    private AnalyticsResponse summarize(UUID owner, UUID monitor, TimeWindow window) {
        var aggregates = analytics.aggregate(owner, monitor, window);
        var byHour = new HashMap<Instant, Aggregate>();
        Aggregate summary = Aggregate.EMPTY;
        for (var row : aggregates) {
            if (row.bucketStart() == null) {
                summary = row;
            } else {
                byHour.put(row.bucketStart(), row);
            }
        }

        var buckets = new ArrayList<AnalyticsResponse.Bucket>();
        for (Instant start = window.from(); start.isBefore(window.to()); start = start.plus(1, ChronoUnit.HOURS)) {
            Instant end = start.plus(1, ChronoUnit.HOURS);
            if (end.isAfter(window.to())) {
                end = window.to();
            }
            var bucket = byHour.getOrDefault(PostgresTime.ceilToMicros(start), Aggregate.EMPTY);
            buckets.add(new AnalyticsResponse.Bucket(start, end, bucket.total(), bucket.up(),
                    bucket.total() - bucket.up(), bucket.uptime(), bucket.avg(), bucket.min(), bucket.max(), bucket.p95()));
        }
        return new AnalyticsResponse(window.from(), window.to(), summary.total(), summary.up(),
                summary.total() - summary.up(), summary.uptime(), summary.avg(), summary.min(), summary.max(),
                summary.p95(), buckets);
    }
}
