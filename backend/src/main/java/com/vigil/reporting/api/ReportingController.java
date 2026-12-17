package com.vigil.reporting.api;

import com.vigil.api.PageRequestDto;
import com.vigil.api.PageResponse;
import com.vigil.checking.api.CheckResponse;
import com.vigil.identity.security.CurrentUser;
import com.vigil.reporting.ReportingService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ReportingController {
    private final ReportingService reporting;

    public ReportingController(ReportingService reporting) {
        this.reporting = reporting;
    }

    @GetMapping("/monitors/{id}/checks")
    PageResponse<CheckResponse> history(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id,
                                        @Valid @ModelAttribute TimeWindow window,
                                        @Valid @ModelAttribute PageRequestDto page) {
        return reporting.history(CurrentUser.from(principal), id, window, page);
    }

    @GetMapping("/monitors/{id}/analytics")
    AnalyticsResponse analytics(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id,
                                @Valid @ModelAttribute TimeWindow window) {
        return reporting.monitorAnalytics(CurrentUser.from(principal), id, window);
    }

    @GetMapping("/dashboard")
    DashboardResponse dashboard(@AuthenticationPrincipal Jwt principal, @Valid @ModelAttribute TimeWindow window) {
        return reporting.dashboard(CurrentUser.from(principal), window);
    }
}
