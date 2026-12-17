# VIGIL technical concepts

Follow a check from the browser to the database, then through the scheduler, reporting, and email delivery.

## From HTTP request to database row

Spring MVC routes requests to controller methods. A request DTO describes the JSON fields clients may send. Jakarta Bean Validation rejects missing or out-of-range data. Response DTOs control the fields exposed to clients. For example, the monitor response includes display state and the last check time, while lease tokens stay in the backend. [Monitor controller](../backend/src/main/java/com/vigil/monitors/api/MonitorController.java) · [Monitor response](../backend/src/main/java/com/vigil/monitors/api/MonitorResponse.java)

The controller delegates to a service, which runs business rules and calls a repository. Constructor injection lets Spring provide each collaborator and gives tests a way to supply their own. A transaction groups database changes that must succeed or roll back together. JDBC is the Java interface for database access. HikariCP reuses database connections, JPA maps entities to rows through Hibernate, and Flyway applies ordered SQL migrations. Reporting also uses JDBC directly for SQL aggregation. [Monitor service](../backend/src/main/java/com/vigil/monitors/MonitorService.java) · [Configuration](../backend/src/main/resources/application.yml) · [Business migration](../backend/src/main/resources/db/migration/V2__business_schema.sql)

## Identity and permissions

Registration stores a BCrypt hash, built from a domain-separated SHA-384 prehash so the supported password lengths fit BCrypt's byte limit. PostgreSQL's unique email constraint resolves simultaneous registrations. Login compares the submitted password against the hash and returns a signed JWT with an account ID and expiry. Spring Security checks the signature and required claims on protected requests. [Password encoder](../backend/src/main/java/com/vigil/identity/security/BCryptPasswordEncoderConfig.java) · [Account repository](../backend/src/main/java/com/vigil/identity/AppUserRepository.java) · [JWT configuration](../backend/src/main/java/com/vigil/identity/security/JwtConfiguration.java)

Authentication establishes the caller's identity. Authorization decides which rows the caller can access. VIGIL takes the owner ID from the JWT and includes it in queries. For an inaccessible monitor, the API returns the same 404 as for a missing monitor. The React client holds tokens in memory and clears account data on logout or expiry. [Current user](../backend/src/main/java/com/vigil/identity/security/CurrentUser.java) · [Monitor repository](../backend/src/main/java/com/vigil/monitors/MonitorRepository.java) · [Browser session](../frontend/src/business/session.tsx)

## Scheduling and safe probes

The scheduler runs about once per second. It consults the capacity of a fixed pool with eight workers and eight queue slots. A worker claims a due row using `FOR UPDATE SKIP LOCKED`, which allows another worker to move past a row already locked. A claim token identifies the attempt and expires after 30 seconds. An advisory lock held on a database session keeps live attempts for a monitor from overlapping, including when a monitor edit invalidates its claim. Network I/O happens outside the claim and completion transactions. [Scheduler](../backend/src/main/java/com/vigil/checking/MonitorScheduler.java) · [Worker pool](../backend/src/main/java/com/vigil/checking/MonitorWorkerPool.java) · [Probe execution](../backend/src/main/java/com/vigil/checking/ProbeExecution.java)

User-supplied URLs make server-side request forgery (SSRF) a concern. VIGIL validates target syntax and destinations, checks every DNS answer, and pins the connection to an approved address through its configured loopback SOCKS relay. HTTPS still validates the original hostname. The probe does not follow redirects and abandons response bodies after receiving headers. A `System.nanoTime()` deadline covers the attempt, while the database clock supplies timestamps and lease times. The production network firewall is a separate boundary that still needs verification. [Target validation](../backend/src/main/java/com/vigil/network/PublicHttpTarget.java) · [HTTP probe](../backend/src/main/java/com/vigil/checking/HttpProbe.java) · [Probe deadline](../backend/src/main/java/com/vigil/checking/ProbeDeadline.java) · [Production checklist](PRODUCTION_CHECKLIST.md)

## Results, incidents, and email

After the probe, a transaction locks the monitor again and accepts the result only if the monitor is enabled and the worker still owns a current lease. It writes the immutable check snapshot, updates the next due time, and applies any incident transition. The first accepted DOWN opens an incident and the first subsequent UP resolves it. A unique database index backs the one-open-incident rule. [Completion](../backend/src/main/java/com/vigil/checking/CheckCompletion.java) · [Incident transitions](../backend/src/main/java/com/vigil/incidents/IncidentTransitions.java)

The transactional outbox is a table of messages waiting to be sent. VIGIL inserts the outbox row in the same database transaction as the incident transition. A separate worker claims due rows, attempts delivery, and records success or retries. It uses a stable Message-ID and caps attempts at five. SMTP acceptance and saving `SENT` are separate events, so retries can deliver duplicate emails after an interrupted acknowledgement. [Outbox](../backend/src/main/java/com/vigil/notifications/NotificationOutbox.java) · [Delivery store](../backend/src/main/java/com/vigil/notifications/NotificationDeliveryStore.java) · [Mailer](../backend/src/main/java/com/vigil/notifications/NotificationMailer.java)

## Reporting and pagination

Uptime means successful recorded checks divided by all recorded checks in the selected window. Three successes and one failure give 75 percent. An empty window has zero counts and null rates. PostgreSQL groups observations by hour and computes statistics from them. P95 estimates the duration at or below which about 95 percent of completed attempts fall. The service fills missing buckets and returns a consistent snapshot. [Aggregation SQL](../backend/src/main/java/com/vigil/reporting/AnalyticsRepository.java) · [Reporting service](../backend/src/main/java/com/vigil/reporting/ReportingService.java)

Keyset pagination starts the next page after the last row's timestamp and UUID. The UUID breaks ties. VIGIL signs cursors and binds them to the owner and the route. History cursors also preserve the effective time window. [Signed cursor](../backend/src/main/java/com/vigil/api/SignedCursor.java) · [History cursor](../backend/src/main/java/com/vigil/reporting/HistoryCursor.java)

Continue with the [REST contract](API_DESIGN.md), [database design](DATABASE_DESIGN.md), or [interview questions](INTERVIEW_PREPARATION.md).
