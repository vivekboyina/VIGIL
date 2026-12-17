# Delivery roadmap

Step 12 implements incident transitions, incident reads and pending outbox events. Each later feature phase requires its own assignment and passing evidence for its exit conditions.

| Step | Scope | Exit condition |
| --- | --- | --- |
| 1. Planning | Contributor rules, project index and seven design documents | All nine files present, links resolve, architecture and ER diagrams agree with text, operations map to requirements and each requirement has a measurable test. No application scaffolding or dependency installation. |
| 2. Foundation | Java 21, Maven Wrapper, Spring Boot and public health endpoints | Resolve dependencies, compile, pass endpoint tests, package and start the service. Both health endpoints return 200 and Actuator omits sensitive details. |
| 3. Database foundation | JPA, PostgreSQL, Flyway, connection pooling and local Compose setup | V1 applies once across two starts. Database health returns 200 when reachable and 503 during an outage. The service-independent tests and package build pass. |
| 4. Entities and repositories | V2 business schema, JPA entities and owner-scoped repositories | Fresh installation, V1 upgrade and repeated startup pass on PostgreSQL. Relationships, ownership, uniqueness, cascades and health contracts pass. |
| 5. DTOs, validation and errors | Request and response types, explicit mappings and centralized MVC exception handling | Boundary, malformed JSON, field error, secret exclusion and status mapping tests pass along with persistence and health regressions. |
| 6. Authentication and authorization | Registration, login, profile, JWT and principal-derived ownership | R1, credential redaction, concurrent duplicate registration and cross-owner tests pass. |
| 7. Monitor management | Owner-scoped CRUD, URL syntax validation, cursor pagination, pause and resume | All monitor routes, invalid and foreign requests, lifecycle transitions and pagination pass on PostgreSQL. |
| 8. Health-check engine | Single-monitor claims, restricted egress, timeouts and check persistence | R3 and application-level egress and claim safeguards pass against controlled fixtures and PostgreSQL. |
| 9. Task scheduling | Sequential due dispatch, durable lease recovery and scheduling toggle | Intervals, overdue monitors, management changes, PostgreSQL contention and continuation after failure pass. |
| 10. Concurrent monitoring | Eight workers, bounded queue, backpressure and graceful shutdown | Saturation, concurrent edits, worker isolation, probe deadlines and restart recovery pass against PostgreSQL and controlled relay fixtures. |
| 11. Analytics and history | Owner-scoped paginated checks, per-monitor analytics and account dashboard | Weighted uptime, latency metrics, UTC boundaries, empty windows, pagination, ownership and PostgreSQL query plans pass. |
| 12. Incident management | Detection, recovery, owner-scoped incident pages and transactional outbox | Failure and recovery thresholds, concurrent and stale completions, rollback and one event per transition pass. |
| Step 13 | SMTP and mock delivery, retries and delivery status | R6 delivery cases pass through retry and restart. |
| 14. Frontend design system | Themed application shell, brand assets, reusable controls and internal preview | Locked dependencies install cleanly. Type, lint, component and build checks pass. Verify keyboard interactions and both themes at desktop and mobile widths. |
| 15. Frontend business pages | Account forms, overview, monitors, incidents, analytics and settings with labeled fixtures | Navigation, forms, management interactions and responsive accessibility pass against isolated fixtures. |
| 16. Frontend API integration | Connect authenticated business pages to the existing API | R7 passes with real API data in light and dark themes. |
| Release verification | Cross-layer regression, OpenAPI review, migration and deployment rehearsal | All R1–R8 scenarios pass on a reproducible build. Verify deployment firewall and relay enforcement in the target environment. Document versions, commands, results and unresolved failures before release. |
