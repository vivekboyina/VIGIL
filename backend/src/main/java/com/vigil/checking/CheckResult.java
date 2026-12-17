package com.vigil.checking;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vigil.monitors.Monitor;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

@Entity
@Table(name = "check_result")
@Immutable
public class CheckResult {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "monitor_id", nullable = false, updatable = false)
    private Monitor monitor;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 4)
    private CheckOutcome outcome;

    @Column(name = "status_code")
    private Integer statusCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_reason", length = 32)
    private FailureReason failureReason;

    @Column(name = "expected_status", nullable = false)
    private int expectedStatus;

    @Column(name = "target_url", nullable = false, length = 2048)
    private String targetUrl;

    protected CheckResult() {}

    public CheckResult(
            Monitor monitor,
            Instant startedAt,
            Instant completedAt,
            long durationMs,
            CheckOutcome outcome,
            Integer statusCode,
            FailureReason failureReason,
            int expectedStatus,
            String targetUrl) {
        this.monitor = monitor;
        this.startedAt = startedAt;
        this.completedAt = completedAt;
        this.durationMs = durationMs;
        this.outcome = outcome;
        this.statusCode = statusCode;
        this.failureReason = failureReason;
        this.expectedStatus = expectedStatus;
        this.targetUrl = targetUrl;
    }

    public UUID getId() {
        return id;
    }

    public Monitor getMonitor() {
        return monitor;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public CheckOutcome getOutcome() {
        return outcome;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public FailureReason getFailureReason() {
        return failureReason;
    }

    public int getExpectedStatus() {
        return expectedStatus;
    }

    public String getTargetUrl() {
        return targetUrl;
    }
}
