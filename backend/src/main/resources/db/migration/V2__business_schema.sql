CREATE TABLE app_user (
    id uuid PRIMARY KEY,
    email text NOT NULL UNIQUE CHECK (email <> '' AND email = lower(btrim(email))),
    password_hash text NOT NULL CHECK (password_hash <> ''),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE monitor (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    name varchar(80) NOT NULL CHECK (name <> '' AND name = btrim(name)),
    url varchar(2048) NOT NULL CHECK (length(url) > 0),
    interval_seconds integer NOT NULL CHECK (interval_seconds BETWEEN 60 AND 86400),
    expected_status integer NOT NULL CHECK (expected_status BETWEEN 200 AND 599),
    alerts_enabled boolean NOT NULL DEFAULT false,
    enabled boolean NOT NULL DEFAULT true,
    latest_outcome varchar(4) CHECK (latest_outcome IN ('UP', 'DOWN')),
    last_checked_at timestamptz,
    next_due_at timestamptz,
    claim_token uuid,
    claim_expires_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((last_checked_at IS NULL) = (latest_outcome IS NULL)),
    CHECK (enabled = (next_due_at IS NOT NULL)),
    CHECK ((claim_token IS NULL) = (claim_expires_at IS NULL)),
    CHECK (enabled OR claim_token IS NULL)
);
CREATE INDEX monitor_owner_created ON monitor (owner_id, created_at DESC, id DESC);
CREATE INDEX monitor_due ON monitor (next_due_at, id) WHERE enabled;

CREATE TABLE check_result (
    id uuid PRIMARY KEY,
    monitor_id uuid NOT NULL REFERENCES monitor(id) ON DELETE CASCADE,
    started_at timestamptz NOT NULL,
    completed_at timestamptz NOT NULL,
    duration_ms bigint NOT NULL CHECK (duration_ms >= 0),
    outcome varchar(4) NOT NULL CHECK (outcome IN ('UP', 'DOWN')),
    status_code integer CHECK (status_code BETWEEN 100 AND 599),
    failure_reason varchar(32) CHECK (failure_reason IN
        ('STATUS_MISMATCH', 'BLOCKED_TARGET', 'DNS_ERROR', 'CONNECTION_ERROR', 'TLS_ERROR', 'TIMEOUT')),
    expected_status integer NOT NULL CHECK (expected_status BETWEEN 200 AND 599),
    target_url varchar(2048) NOT NULL CHECK (length(target_url) > 0),
    CHECK (
        (outcome = 'UP' AND failure_reason IS NULL AND status_code IS NOT NULL AND status_code = expected_status)
        OR (outcome = 'DOWN' AND failure_reason IS NOT NULL AND (
            (failure_reason = 'STATUS_MISMATCH' AND status_code IS NOT NULL AND status_code <> expected_status)
            OR (failure_reason <> 'STATUS_MISMATCH' AND status_code IS NULL)
        ))
    )
);
CREATE INDEX check_monitor_completed ON check_result (monitor_id, completed_at DESC, id DESC);

CREATE TABLE incident (
    id uuid PRIMARY KEY,
    monitor_id uuid NOT NULL REFERENCES monitor(id) ON DELETE CASCADE,
    opened_at timestamptz NOT NULL,
    recovered_at timestamptz CHECK (recovered_at >= opened_at),
    opening_reason varchar(32) NOT NULL CHECK (opening_reason IN
        ('STATUS_MISMATCH', 'BLOCKED_TARGET', 'DNS_ERROR', 'CONNECTION_ERROR', 'TLS_ERROR', 'TIMEOUT'))
);
CREATE UNIQUE INDEX incident_one_open ON incident (monitor_id) WHERE recovered_at IS NULL;
CREATE INDEX incident_monitor_opened ON incident (monitor_id, opened_at DESC, id DESC);

CREATE TABLE notification_event (
    id uuid PRIMARY KEY,
    incident_id uuid NOT NULL REFERENCES incident(id) ON DELETE CASCADE,
    kind varchar(16) NOT NULL CHECK (kind IN ('OPENED', 'RECOVERED')),
    recipient text NOT NULL CHECK (recipient <> ''),
    state varchar(16) NOT NULL CHECK (state IN ('PENDING', 'SENDING', 'SENT', 'FAILED')),
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    available_at timestamptz NOT NULL,
    lease_token uuid,
    lease_expires_at timestamptz,
    sent_at timestamptz,
    UNIQUE (incident_id, kind),
    CHECK ((lease_token IS NULL) = (lease_expires_at IS NULL)),
    CHECK ((state = 'SENDING') = (lease_token IS NOT NULL)),
    CHECK ((state = 'SENT') = (sent_at IS NOT NULL))
);
CREATE INDEX notification_state_available ON notification_event (state, available_at);
