package com.vigil.monitors.api;

import com.vigil.api.PageRequestDto;
import com.vigil.api.PageResponse;
import com.vigil.identity.security.CurrentUser;
import com.vigil.monitors.MonitorService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/monitors")
public class MonitorController {
    private final MonitorService monitors;

    public MonitorController(MonitorService monitors) {
        this.monitors = monitors;
    }

    @PostMapping
    ResponseEntity<MonitorResponse> create(@AuthenticationPrincipal Jwt principal,
                                           @Valid @RequestBody CreateMonitorRequest input) {
        MonitorResponse monitor = monitors.create(CurrentUser.from(principal), input);
        return ResponseEntity.created(URI.create("/api/v1/monitors/" + monitor.id())).body(monitor);
    }

    @GetMapping
    PageResponse<MonitorResponse> list(@AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute PageRequestDto page) {
        return monitors.list(CurrentUser.from(principal), page);
    }

    @GetMapping("/{id}")
    MonitorResponse get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return monitors.get(CurrentUser.from(principal), id);
    }

    @PatchMapping("/{id}")
    MonitorResponse update(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id,
                           @Valid @RequestBody UpdateMonitorRequest input) {
        return monitors.update(CurrentUser.from(principal), id, input);
    }

    @PutMapping("/{id}/pause")
    MonitorResponse pause(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return monitors.pause(CurrentUser.from(principal), id);
    }

    @PutMapping("/{id}/resume")
    MonitorResponse resume(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return monitors.resume(CurrentUser.from(principal), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        monitors.delete(CurrentUser.from(principal), id);
    }
}
