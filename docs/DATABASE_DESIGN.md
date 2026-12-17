# Database design

Use PostgreSQL database `vigil_db`, UUID primary keys and `timestamptz` instants. Flyway owns schema evolution. Hibernate validates mappings. Foreign keys below are required and cascade on parent deletion.

V1 executes `SELECT 1` and records its checksum. V2 creates the five domain tables below. Hibernate validates their mappings at startup. Each child maps a lazy parent reference. PostgreSQL owns cascading deletes, and entities have no cascading persist or remove operations.

```mermaid
erDiagram
    app_user ||--o{ monitor : owns
    monitor ||--o{ check_result : records
    monitor ||--o{ incident : experiences
    incident ||--o{ notification_event : triggers
```

| Table | Columns beyond the primary key `id` | Constraints and access paths |
| --- | --- | --- |
| app_user | email, password_hash, created_at | Unique normalized email. Never persist plaintext passwords. |
| monitor | owner_id, name, url, interval_seconds, expected_status, alerts_enabled, enabled, latest_outcome, last_checked_at, next_due_at, claim_token, claim_expires_at, created_at, updated_at | Index (owner_id, created_at, id). Partial due-time index on enabled rows. Apply R2 bounds. Latest outcome and check time start null. Disabled rows have no due time or claim. Lease fields are either both set or both null. |
| check_result | monitor_id, started_at, completed_at, duration_ms, outcome, status_code, failure_reason, expected_status, target_url | Immutable snapshot of target and expectation. Duration ≥ 0. Status nullable for transport/policy failures. UP requires expected status and null reason. DOWN requires a reason. Index (monitor_id, completed_at DESC, id DESC). |
| incident | monitor_id, opened_at, recovered_at, opening_reason | Null recovery means open. Partial unique index on monitor_id where recovered_at is null. Recovery ≥ opening. Index (monitor_id, opened_at DESC, id DESC). |
| notification_event | incident_id, kind, recipient, state, attempts, available_at, lease_token, lease_expires_at, sent_at | Unique (incident_id, kind). Kind OPENED or RECOVERED. State PENDING, SENDING, SENT or FAILED. Index (state, available_at). Reclaim expired SENDING leases. |

Check result, monitor summary, incident and alert writes share one transaction as defined in [Architecture](ARCHITECTURE.md). Derive display state from enabled and latest_outcome. Derive incident duration from timestamps. Use database time for claiming and ordering persisted transitions, and a monotonic clock for measured probe latency.

The existing partial unique incident index permits one open incident per monitor. The outbox unique key permits one event per incident and transition kind. An accepted check consumes its lease while holding the monitor row lock, so replayed or stale completions produce zero additional rows.

The notification worker increments attempts when it claims a row. Only the matching lease token can record relay acceptance, schedule a retry through `available_at` or mark the event failed. An abandoned lease on the fifth attempt becomes terminal after expiration. In mock mode `SENT` records simulated delivery.

Keep observations until the monitor is deleted in the initial release. Deletion cascades to history and queued mail. An email already handed to the transport can still arrive. Scope child reads through monitor.owner_id, including aggregates. Store only the URL supplied by the owner and advise against embedding secrets in it.

Reporting uses the owner index on `monitor` and the existing `check_monitor_completed` index for completion ranges and cursor pagination. PostgreSQL computes window and hourly aggregates. Reporting reads a consistent snapshot of monitor state, incident count and check statistics.
