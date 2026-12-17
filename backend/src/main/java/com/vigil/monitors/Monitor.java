package com.vigil.monitors;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vigil.checking.CheckOutcome;
import com.vigil.identity.AppUser;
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
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "monitor")
public class Monitor {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private AppUser owner;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "url", nullable = false, length = 2048)
    private String url;

    @Column(name = "interval_seconds", nullable = false)
    private int intervalSeconds;

    @Column(name = "expected_status", nullable = false)
    private int expectedStatus;

    @Column(name = "alerts_enabled", nullable = false)
    private boolean alertsEnabled;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "latest_outcome", length = 4)
    private CheckOutcome latestOutcome;

    @Column(name = "last_checked_at")
    private Instant lastCheckedAt;

    @Column(name = "next_due_at")
    private Instant nextDueAt;

    @Column(name = "claim_token")
    private UUID claimToken;

    @Column(name = "claim_expires_at")
    private Instant claimExpiresAt;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp(source = SourceType.DB)
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Monitor() {}

    public Monitor(
            AppUser owner,
            String name,
            String url,
            int intervalSeconds,
            int expectedStatus,
            boolean alertsEnabled,
            Instant nextDueAt) {
        this.owner = owner;
        this.name = name.strip();
        this.url = url;
        this.intervalSeconds = intervalSeconds;
        this.expectedStatus = expectedStatus;
        this.alertsEnabled = alertsEnabled;
        this.nextDueAt = Objects.requireNonNull(nextDueAt);
        this.enabled = true;
    }

    public UUID getId() {
        return id;
    }

    public AppUser getOwner() {
        return owner;
    }

    public String getName() {
        return name;
    }

    public String getUrl() {
        return url;
    }

    public int getIntervalSeconds() {
        return intervalSeconds;
    }

    public int getExpectedStatus() {
        return expectedStatus;
    }

    public boolean isAlertsEnabled() {
        return alertsEnabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public CheckOutcome getLatestOutcome() {
        return latestOutcome;
    }

    public Instant getLastCheckedAt() {
        return lastCheckedAt;
    }

    public Instant getNextDueAt() {
        return nextDueAt;
    }

    public UUID getClaimToken() {
        return claimToken;
    }

    public Instant getClaimExpiresAt() {
        return claimExpiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public MonitorState getState() {
        if (!enabled) {
            return MonitorState.PAUSED;
        }
        if (latestOutcome == null) {
            return MonitorState.UNKNOWN;
        }
        return latestOutcome == CheckOutcome.UP ? MonitorState.UP : MonitorState.DOWN;
    }

    void reconfigure(String name, String url, int interval, int expected, boolean alerts, Instant now) {
        if (this.name.equals(name) && this.url.equals(url) && intervalSeconds == interval
                && expectedStatus == expected && alertsEnabled == alerts) {
            return;
        }
        this.name = name;
        this.url = url;
        intervalSeconds = interval;
        expectedStatus = expected;
        alertsEnabled = alerts;
        resetCheckSchedule(enabled ? now : null);
    }

    void pause() {
        if (enabled) {
            enabled = false;
            resetCheckSchedule(null);
        }
    }

    void resume(Instant now) {
        if (!enabled) {
            enabled = true;
            resetCheckSchedule(now);
        }
    }

    private void resetCheckSchedule(Instant nextDue) {
        nextDueAt = nextDue;
        claimToken = null;
        claimExpiresAt = null;
    }

    boolean claimCheck(UUID token, Instant now) {
        if (!enabled || nextDueAt.isAfter(now) || (claimExpiresAt != null && claimExpiresAt.isAfter(now))) {
            return false;
        }
        claimToken = token;
        claimExpiresAt = now.plusSeconds(30);
        return true;
    }

    boolean completeCheck(UUID token, CheckOutcome outcome, Instant now) {
        if (!enabled || !token.equals(claimToken) || !claimExpiresAt.isAfter(now)) {
            return false;
        }
        latestOutcome = outcome;
        lastCheckedAt = now;
        resetCheckSchedule(now.plusSeconds(intervalSeconds));
        return true;
    }

    void releaseCheck(UUID token) {
        if (token.equals(claimToken)) {
            resetCheckSchedule(nextDueAt);
        }
    }
}
