package com.vigil.incidents;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vigil.checking.FailureReason;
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

@Entity
@Table(name = "incident")
public class Incident {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "monitor_id", nullable = false, updatable = false)
    private Monitor monitor;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    @Column(name = "recovered_at")
    private Instant recoveredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "opening_reason", nullable = false, length = 32)
    private FailureReason openingReason;

    protected Incident() {}

    public Incident(Monitor monitor, Instant openedAt, FailureReason openingReason) {
        this.monitor = monitor;
        this.openedAt = openedAt;
        this.openingReason = openingReason;
    }

    public UUID getId() {
        return id;
    }

    public Monitor getMonitor() {
        return monitor;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public Instant getRecoveredAt() {
        return recoveredAt;
    }

    public FailureReason getOpeningReason() {
        return openingReason;
    }

    void recover(Instant at) {
        // A backward wall-clock adjustment must not produce a negative duration.
        recoveredAt = at.isBefore(openedAt) ? openedAt : at;
    }
}
