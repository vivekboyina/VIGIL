package com.vigil.incidents;

import com.vigil.api.PageRequestDto;
import com.vigil.api.PageResponse;
import com.vigil.api.error.ResourceNotFoundException;
import com.vigil.identity.security.CurrentUser;
import com.vigil.incidents.api.IncidentResponse;
import com.vigil.monitors.MonitorRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class IncidentQueries {
    private final IncidentRepository incidents;
    private final MonitorRepository monitors;
    private final IncidentCursor cursors;
    private final Clock clock;

    IncidentQueries(IncidentRepository incidents, MonitorRepository monitors, IncidentCursor cursors, Clock clock) {
        this.incidents = incidents;
        this.monitors = monitors;
        this.cursors = cursors;
        this.clock = clock;
    }

    public PageResponse<IncidentResponse> history(CurrentUser user, UUID monitor, PageRequestDto page) {
        if (!monitors.existsByIdAndOwner_Id(monitor, user.id())) {
            throw new ResourceNotFoundException();
        }
        PageRequest limit = PageRequest.ofSize(page.limit());
        Slice<Incident> selected;
        if (page.cursor() == null) {
            selected = incidents.findByMonitor_IdAndMonitor_Owner_IdOrderByOpenedAtDescIdDesc(monitor, user.id(), limit);
        } else {
            var position = cursors.decode(user.id(), monitor, page.cursor());
            selected = incidents.findOwnedHistoryBefore(monitor, user.id(), position.openedAt(), position.incidentId(), limit);
        }
        Instant asOf = clock.instant();
        return page(user.id(), monitor, selected.map(row -> IncidentResponse.from(
                row.getId(), monitor, row.getOpenedAt(), row.getRecoveredAt(), row.getOpeningReason(), asOf)));
    }

    public PageResponse<IncidentResponse> active(CurrentUser user, PageRequestDto page) {
        PageRequest limit = PageRequest.ofSize(page.limit());
        Slice<IncidentRepository.ActiveIncident> selected;
        if (page.cursor() == null) {
            selected = incidents.findOwnedActive(user.id(), limit);
        } else {
            var position = cursors.decode(user.id(), null, page.cursor());
            selected = incidents.findOwnedActiveBefore(user.id(), position.openedAt(), position.incidentId(), limit);
        }
        Instant asOf = clock.instant();
        return page(user.id(), null, selected.map(row -> IncidentResponse.from(
                row.getId(), row.getMonitorId(), row.getOpenedAt(), null, row.getOpeningReason(), asOf)));
    }

    private PageResponse<IncidentResponse> page(UUID owner, UUID monitor, Slice<IncidentResponse> slice) {
        String next = null;
        if (slice.hasNext()) {
            IncidentResponse last = slice.getContent().getLast();
            next = cursors.encode(owner, monitor, last.openedAt(), last.id());
        }
        return new PageResponse<>(slice.getContent(), next);
    }
}
