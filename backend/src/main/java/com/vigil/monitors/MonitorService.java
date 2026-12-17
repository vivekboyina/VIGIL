package com.vigil.monitors;

import com.vigil.api.PageRequestDto;
import com.vigil.api.PageResponse;
import com.vigil.api.error.ResourceNotFoundException;
import com.vigil.identity.AppUserRepository;
import com.vigil.identity.security.CurrentUser;
import com.vigil.monitors.api.CreateMonitorRequest;
import com.vigil.monitors.api.MonitorResponse;
import com.vigil.monitors.api.UpdateMonitorRequest;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MonitorService {
    private final MonitorRepository monitors;
    private final AppUserRepository users;
    private final MonitorCursor cursors;
    private final Clock clock;

    MonitorService(MonitorRepository monitors, AppUserRepository users, MonitorCursor cursors, Clock clock) {
        this.monitors = monitors;
        this.users = users;
        this.cursors = cursors;
        this.clock = clock;
    }

    @Transactional
    public MonitorResponse create(CurrentUser user, CreateMonitorRequest input) {
        var owner = users.findById(user.id()).orElseThrow(() -> new BadCredentialsException("Authentication failed."));
        Monitor monitor = monitors.save(new Monitor(owner, input.getName(), input.getUrl(), input.getIntervalSeconds(),
                input.getExpectedStatus(), input.getAlertsEnabled(), clock.instant()));
        return flushAndMap(monitor);
    }

    public MonitorResponse get(CurrentUser user, UUID id) {
        return monitors.findByIdAndOwner_Id(id, user.id())
                .map(MonitorResponse::from).orElseThrow(ResourceNotFoundException::new);
    }

    public PageResponse<MonitorResponse> list(CurrentUser user, PageRequestDto input) {
        var page = PageRequest.ofSize(input.limit());
        Slice<Monitor> slice;
        if (input.cursor() == null) {
            slice = monitors.findByOwner_IdOrderByCreatedAtDescIdDesc(user.id(), page);
        } else {
            var position = cursors.decode(user.id(), input.cursor());
            slice = monitors.findOwnedAfter(user.id(), position.createdAt(), position.id(), page);
        }
        String next = slice.hasNext() ? cursors.encode(user.id(), slice.getContent().getLast()) : null;
        return new PageResponse<>(slice.map(MonitorResponse::from).getContent(), next);
    }

    @Transactional
    public MonitorResponse update(CurrentUser user, UUID id, UpdateMonitorRequest input) {
        Monitor monitor = lock(user, id);
        monitor.reconfigure(
                Objects.requireNonNullElse(input.getName(), monitor.getName()),
                Objects.requireNonNullElse(input.getUrl(), monitor.getUrl()),
                Objects.requireNonNullElse(input.getIntervalSeconds(), monitor.getIntervalSeconds()),
                Objects.requireNonNullElse(input.getExpectedStatus(), monitor.getExpectedStatus()),
                Objects.requireNonNullElse(input.getAlertsEnabled(), monitor.isAlertsEnabled()),
                clock.instant());
        return flushAndMap(monitor);
    }

    @Transactional
    public MonitorResponse pause(CurrentUser user, UUID id) {
        Monitor monitor = lock(user, id);
        monitor.pause();
        return flushAndMap(monitor);
    }

    @Transactional
    public MonitorResponse resume(CurrentUser user, UUID id) {
        Monitor monitor = lock(user, id);
        if (!monitor.isEnabled()) {
            monitor.resume(clock.instant());
        }
        return flushAndMap(monitor);
    }

    @Transactional
    public void delete(CurrentUser user, UUID id) {
        if (monitors.deleteOwned(id, user.id()) == 0) {
            throw new ResourceNotFoundException();
        }
    }

    private Monitor lock(CurrentUser user, UUID id) {
        return monitors.lockOwned(id, user.id()).orElseThrow(ResourceNotFoundException::new);
    }

    private MonitorResponse flushAndMap(Monitor monitor) {
        monitors.flush();
        return MonitorResponse.from(monitor);
    }
}
