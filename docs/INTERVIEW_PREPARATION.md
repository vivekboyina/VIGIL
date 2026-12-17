# VIGIL interview preparation

50 project-specific questions and answers. The source links point to the implementations, tests, and reports behind each answer.

## Architecture and persistence

### 1. Why did you use a modular monolith?

One Spring Boot process contains identity, monitors, checking, incidents, notifications, and reporting. Feature boundaries keep responsibilities visible, while a shared PostgreSQL transaction can commit related check and incident changes together. [ARCHITECTURE.md](../docs/ARCHITECTURE.md#module-boundaries)

### 2. Walk through a create-monitor request.

Spring MVC binds and validates the DTO. The controller gets the owner from the JWT, calls the service, and returns a 201 response with the monitor and its Location. The service resolves the owner and persists the monitor. [MonitorController.java](../backend/src/main/java/com/vigil/monitors/api/MonitorController.java) · [MonitorService.java](../backend/src/main/java/com/vigil/monitors/MonitorService.java)

### 3. What does constructor injection buy you?

Dependencies are declared in the constructor. Spring supplies them at runtime, and tests can construct the service with controlled implementations or mocks. [MonitorService.java](../backend/src/main/java/com/vigil/monitors/MonitorService.java)

### 4. How do create and PATCH validation differ?

Creation requires the monitor fields and defaults the email-alert flag to false. PATCH accepts a subset of fields, preserves omitted values, and rejects empty objects and explicit nulls. [CreateMonitorRequest.java](../backend/src/main/java/com/vigil/monitors/api/CreateMonitorRequest.java) · [UpdateMonitorRequest.java](../backend/src/main/java/com/vigil/monitors/api/UpdateMonitorRequest.java) · [ApiExceptionHandler.java](../backend/src/main/java/com/vigil/api/error/ApiExceptionHandler.java)

### 5. How is request size bounded before JSON parsing?

Jackson request-body advice checks a declared length and then reads at most 16 KiB plus one byte. That second check also applies with no declared length. Oversized JSON receives 413 with `PAYLOAD_TOO_LARGE`. [JsonBodyLimit.java](../backend/src/main/java/com/vigil/api/JsonBodyLimit.java) · [DtoMvcTests.java](../backend/src/test/java/com/vigil/api/DtoMvcTests.java)

### 6. Why return DTOs and problem details?

DTOs fix the payload shape and leave credentials or lease fields inside the backend. Central error handling maps exceptions to stable codes and field messages and omits submitted values and internal exception details. [MonitorResponse.java](../backend/src/main/java/com/vigil/monitors/api/MonitorResponse.java) · [ApiExceptionHandler.java](../backend/src/main/java/com/vigil/api/error/ApiExceptionHandler.java)

### 7. How does the schema evolve?

Flyway records applied versions and checksums. V1 runs a connectivity SQL statement and V2 creates the domain schema. Hibernate validates the mappings on startup. [V1__verify_database.sql](../backend/src/main/resources/db/migration/V1__verify_database.sql) · [V2__business_schema.sql](../backend/src/main/resources/db/migration/V2__business_schema.sql) · [application.yml](../backend/src/main/resources/application.yml)

### 8. Which relationships shape monitoring history?

A user owns monitors. A monitor has check results and incidents. Each incident can have notification events. PostgreSQL foreign keys cascade deletions, while entities use lazy parent references. [DATABASE_DESIGN.md](../docs/DATABASE_DESIGN.md) · [CheckResult.java](../backend/src/main/java/com/vigil/checking/CheckResult.java)

### 9. Why use both JPA and SQL via JDBC?

JPA maps domain entities and supports repository queries for workflows such as monitor edits. Reporting uses parameterized SQL to aggregate and project data where PostgreSQL can compute it directly. [MonitorRepository.java](../backend/src/main/java/com/vigil/monitors/MonitorRepository.java) · [AnalyticsRepository.java](../backend/src/main/java/com/vigil/reporting/AnalyticsRepository.java)

### 10. What does the Hikari pool size protect?

It limits the application to 16 pooled connections per instance. Probe and mail advisory locks hold sessions during external I/O, so one must account for those alongside API and transaction work. [application.yml](../backend/src/main/resources/application.yml) · [ProbeExecution.java](../backend/src/main/java/com/vigil/checking/ProbeExecution.java)

## Authentication and API security

### 11. How is a password stored?

A domain-separated SHA-384 prehash is Base64-encoded and passed to BCrypt at cost 12. The prehash fits BCrypt’s 72-byte limit while retaining the entire supported password input. [BCryptPasswordEncoderConfig.java](../backend/src/main/java/com/vigil/identity/security/BCryptPasswordEncoderConfig.java)

### 12. How do you prevent two accounts with the same email?

Registration normalizes the email before persistence. PostgreSQL enforces uniqueness, and the insert uses ON CONFLICT DO NOTHING so a concurrent loser receives a conflict response. [AuthenticationController.java](../backend/src/main/java/com/vigil/identity/api/AuthenticationController.java) · [AppUserRepository.java](../backend/src/main/java/com/vigil/identity/AppUserRepository.java)

### 13. Why does login use a dummy password hash?

An unknown account still triggers verification against a BCrypt hash. That reduces the timing difference between unknown accounts and incorrect passwords, and both paths return the same generic authentication error. [AuthenticationService.java](../backend/src/main/java/com/vigil/identity/AuthenticationService.java)

### 14. What does the API verify in a JWT?

It verifies the HS256 signature and validates issuer, audience, UUID subject, issuance, and expiry. The security filter also requires the user scope for protected routes. [JwtConfiguration.java](../backend/src/main/java/com/vigil/identity/security/JwtConfiguration.java) · [SecurityConfiguration.java](../backend/src/main/java/com/vigil/identity/security/SecurityConfiguration.java)

### 15. How long do access tokens last?

The default and maximum are 900 seconds. The configuration accepts 1–900 seconds. A fresh login is required after expiry. [JwtTokens.java](../backend/src/main/java/com/vigil/identity/security/JwtTokens.java) · [application.yml](../backend/src/main/resources/application.yml)

### 16. How do you prevent cross-account reads and writes?

The server takes the account ID from the authenticated subject and uses it in owner-scoped reads and row locks. A foreign monitor ID and a missing ID both return 404. [CurrentUser.java](../backend/src/main/java/com/vigil/identity/security/CurrentUser.java) · [MonitorRepository.java](../backend/src/main/java/com/vigil/monitors/MonitorRepository.java) · [MonitorManagementIT.java](../backend/src/test/java/com/vigil/monitors/MonitorManagementIT.java)

### 17. What is the difference between 401, 403, and 404 here?

A missing or invalid bearer token gives 401. An authenticated caller without the required scope gives 403. A resource outside the caller’s ownership scope gives 404. [SecurityConfiguration.java](../backend/src/main/java/com/vigil/identity/security/SecurityConfiguration.java) · [ApiExceptionHandler.java](../backend/src/main/java/com/vigil/api/error/ApiExceptionHandler.java)

### 18. What limits registration and login attempts?

A fixed 60-second window allows 30 attempts per socket peer and 10 per normalized account per instance. Bounded maps limit memory usage. The proxy’s peer address can affect how requests share a bucket. [AuthRateLimiter.java](../backend/src/main/java/com/vigil/identity/AuthRateLimiter.java) · [SECURITY_AUDIT.md](../docs/SECURITY_AUDIT.md)

### 19. How are CORS and CSRF handled?

CORS permits a single configured origin with allowed methods and headers and credentials disabled. The API uses stateless bearer headers, so the security configuration disables CSRF for that authentication flow. [SecurityConfiguration.java](../backend/src/main/java/com/vigil/identity/security/SecurityConfiguration.java)

### 20. What does logout do?

The React client clears the token and query cache. A previously issued token remains valid until expiry if presented to the API and still meets its validation checks. [session.tsx](../frontend/src/business/session.tsx) · [JwtConfiguration.java](../backend/src/main/java/com/vigil/identity/security/JwtConfiguration.java)

## Scheduling and probe transport

### 21. How does a due monitor get picked?

A fixed-delay tick considers available worker and queue capacity. A worker asks PostgreSQL for the oldest eligible, enabled row, ordered by due time and ID. [MonitorScheduler.java](../backend/src/main/java/com/vigil/checking/MonitorScheduler.java) · [MonitorRepository.java](../backend/src/main/java/com/vigil/monitors/MonitorRepository.java)

### 22. How does the scheduler apply backpressure?

Each instance has eight worker threads and up to eight queue slots. Workers claim rows at execution time. Monitors that cannot be submitted remain due in PostgreSQL. [MonitorWorkerPool.java](../backend/src/main/java/com/vigil/checking/MonitorWorkerPool.java) · [MonitorConcurrencyIT.java](../backend/src/test/java/com/vigil/checking/MonitorConcurrencyIT.java)

### 23. What does FOR UPDATE SKIP LOCKED do for a claim?

It locks a candidate row for the claim transaction and lets other claimers pass over locked rows. A successful claim saves a unique token and its expiry before network I/O. [MonitorRepository.java](../backend/src/main/java/com/vigil/monitors/MonitorRepository.java) · [MonitorProbeClaims.java](../backend/src/main/java/com/vigil/monitors/MonitorProbeClaims.java)

### 24. Why use an advisory lock alongside the lease?

A lease controls whether a completion is accepted. A session advisory lock protects the live network check from overlapping another check for the same monitor, even if an edit invalidates the lease. External I/O runs outside the transaction. [ProbeExecution.java](../backend/src/main/java/com/vigil/checking/ProbeExecution.java) · [HealthCheckService.java](../backend/src/main/java/com/vigil/checking/HealthCheckService.java)

### 25. What happens when you edit or pause during a check?

An effective edit invalidates the in-flight lease and makes an enabled monitor due immediately. Pause invalidates the lease and clears the due time. A stale completion cannot update the monitor or insert a check. [Monitor.java](../backend/src/main/java/com/vigil/monitors/Monitor.java) · [CheckCompletion.java](../backend/src/main/java/com/vigil/checking/CheckCompletion.java)

### 26. What happens after a missed interval or restart?

The next due time is completion time plus the interval. Missed intervals add no synthetic history. Outstanding leases can expire and become eligible after restart. [Monitor.java](../backend/src/main/java/com/vigil/monitors/Monitor.java) · [MonitorSchedulingIT.java](../backend/src/test/java/com/vigil/checking/MonitorSchedulingIT.java)

### 27. Why use a database clock and System.nanoTime()?

Database time coordinates due times, leases, and persisted instants. The monotonic timer measures elapsed probe duration without depending on adjustments to the wall clock. [DatabaseClock.java](../backend/src/main/java/com/vigil/monitors/DatabaseClock.java) · [ProbeDeadline.java](../backend/src/main/java/com/vigil/checking/ProbeDeadline.java)

### 28. How do you guard against an unsafe target or DNS rebinding?

VIGIL validates URL syntax and public destinations, rejects a DNS answer set containing an unsafe address, and supplies an approved numeric address to the trusted relay. An enforced deployment firewall remains a separate requirement. [PublicHttpTarget.java](../backend/src/main/java/com/vigil/network/PublicHttpTarget.java) · [HttpProbe.java](../backend/src/main/java/com/vigil/checking/HttpProbe.java) · [PinnedProxy.java](../backend/src/main/java/com/vigil/checking/PinnedProxy.java)

### 29. How does a pinned connection preserve HTTPS verification?

HttpClient sends the request using the original URL through a single-use loopback proxy. The upstream tunnel uses the approved address, while the client verifies the certificate against the original hostname. [HttpProbe.java](../backend/src/main/java/com/vigil/checking/HttpProbe.java) · [PinnedProxy.java](../backend/src/main/java/com/vigil/checking/PinnedProxy.java)

### 30. What data and time limits does a probe enforce?

A probe uses one ten-second budget, with a three-second connection cap. Redirects are disabled. The bridge bounds transfer, and HttpClient closes the response body after headers. A result stores status, timing, and failure classification. [HttpProbe.java](../backend/src/main/java/com/vigil/checking/HttpProbe.java) · [PinnedProxy.java](../backend/src/main/java/com/vigil/checking/PinnedProxy.java) · [HttpProbeTests.java](../backend/src/test/java/com/vigil/checking/HttpProbeTests.java)

## Incidents, outbox, and analytics

### 31. What writes share the check-completion transaction?

A valid lease is consumed under the monitor row lock. The transaction updates the monitor state and due time, appends a check result, and applies any incident or outbox transition. [CheckCompletion.java](../backend/src/main/java/com/vigil/checking/CheckCompletion.java) · [IncidentLifecycleIT.java](../backend/src/test/java/com/vigil/checking/IncidentLifecycleIT.java)

### 32. When does an incident open or recover?

The first accepted DOWN opens an incident. Further failures leave it open. The first accepted UP records recovery. A partial unique index permits one open incident per monitor. [IncidentTransitions.java](../backend/src/main/java/com/vigil/incidents/IncidentTransitions.java) · [V2__business_schema.sql](../backend/src/main/resources/db/migration/V2__business_schema.sql)

### 33. Why insert an outbox row alongside an incident transition?

The database can commit the incident and its pending email event together. SMTP runs later, so transport failures do not roll back monitoring state. A unique incident-and-kind key prevents duplicate transition rows. [NotificationOutbox.java](../backend/src/main/java/com/vigil/notifications/NotificationOutbox.java) · [NotificationProcessor.java](../backend/src/main/java/com/vigil/notifications/NotificationProcessor.java) · [DATABASE_DESIGN.md](../docs/DATABASE_DESIGN.md)

### 34. How does notification retry work?

The worker claims a due row, increments attempts, and uses a one-minute lease. Failures retry after 1, 5, 15, and 60 minutes. Five failed or abandoned attempts make the event terminal. [NotificationDeliveryStore.java](../backend/src/main/java/com/vigil/notifications/NotificationDeliveryStore.java) · [NotificationDeliveryIT.java](../backend/src/test/java/com/vigil/notifications/NotificationDeliveryIT.java)

### 35. Do email deliveries have exactly-once semantics?

The database deduplicates outbox events per incident and transition kind. If SMTP accepts a message and the application cannot record the acknowledgement, a retry can send it again. A stable Message-ID identifies retries of the same event. [NotificationMailer.java](../backend/src/main/java/com/vigil/notifications/NotificationMailer.java) · [ARCHITECTURE.md](../docs/ARCHITECTURE.md#check-lifecycle)

### 36. What happens to data when a monitor is deleted?

PostgreSQL cascades deletion to checks and incidents, then to notification events. An email already handed to the transport can still arrive. [V2__business_schema.sql](../backend/src/main/resources/db/migration/V2__business_schema.sql) · [DATABASE_DESIGN.md](../docs/DATABASE_DESIGN.md)

### 37. How do time-window boundaries work?

Analytics and check history accept a half-open UTC window using completion time. The start is included and the end is excluded. Both bounds are supplied together, default to the preceding 24 hours when omitted, and may span at most 30 days. [TimeWindow.java](../backend/src/main/java/com/vigil/reporting/api/TimeWindow.java) · [ReportingService.java](../backend/src/main/java/com/vigil/reporting/ReportingService.java)

### 38. How is uptime computed across monitors?

Uptime is 100 times successful recorded checks divided by completed checks. Each check carries equal weight, so a monitor checked more frequently contributes more observations. A window with zero checks has null uptime. [AnalyticsRepository.java](../backend/src/main/java/com/vigil/reporting/AnalyticsRepository.java) · [ReportingIT.java](../backend/src/test/java/com/vigil/reporting/ReportingIT.java)

### 39. How are hourly latency and P95 calculated?

PostgreSQL groups observations into one-hour bins from the window start and computes continuous P95 from elapsed durations, including failed attempts with measured durations. The service fills empty buckets with zero counts and null statistics. [AnalyticsRepository.java](../backend/src/main/java/com/vigil/reporting/AnalyticsRepository.java) · [ReportingService.java](../backend/src/main/java/com/vigil/reporting/ReportingService.java)

### 40. How can pagination remain stable when new results arrive?

Keyset paging starts after the previous page’s timestamp and UUID in a fixed order. Signed tokens bind cursors to the owner and route, and history cursors preserve the effective time window. [SignedCursor.java](../backend/src/main/java/com/vigil/api/SignedCursor.java) · [HistoryCursor.java](../backend/src/main/java/com/vigil/reporting/HistoryCursor.java) · [CheckResultRepository.java](../backend/src/main/java/com/vigil/checking/CheckResultRepository.java)

## Frontend, testing, and deployment trade-offs

### 41. Why share a query between Overview and Analytics?

For the same time range, both use the dashboard query key. Analytics selects the analytics portion from the cached dashboard response, avoiding another GET while the data is fresh. [Reporting.tsx](../frontend/src/business/Reporting.tsx) · [Routes.test.tsx](../frontend/src/business/Routes.test.tsx)

### 42. How does a network error affect the UI?

The API client wraps transport and HTTP failures in a typed error. Query-backed pages show an error with Retry and keep previously loaded data when available. Unauthorized responses can expire the active session. [api.ts](../frontend/src/business/api.ts) · [common.tsx](../frontend/src/business/common.tsx)

### 43. How do search and state filters work?

The monitor endpoint returns signed pages in fixed order. The client walks a bounded number of pages, filters names, URLs, and monitor states, and advances using the API’s cursor. [api.ts](../frontend/src/business/api.ts) · [Monitors.tsx](../frontend/src/business/Monitors.tsx)

### 44. How can someone read a chart without relying on the graph?

The chart gives a labeled region and a View values control that toggles a paginated table of the represented time-series values. [charts.tsx](../frontend/src/business/charts.tsx) · [workflows.mjs](../e2e/workflows.mjs)

### 45. Why use PostgreSQL integration tests as well as fast unit tests?

The service-independent tests cover DTO validation and isolated behavior. Real PostgreSQL tests exercise Flyway, database constraints, advisory locks, concurrent claims, and SQL reporting semantics. [PostgresRepositoryIT.java](../backend/src/test/java/com/vigil/PostgresRepositoryIT.java) · [MonitorConcurrencyIT.java](../backend/src/test/java/com/vigil/checking/MonitorConcurrencyIT.java) · [TESTING_STRATEGY.md](../docs/TESTING_STRATEGY.md)

### 46. What does the browser suite run against?

Playwright drives the packaged Spring Boot app and Vite production bundle with a disposable PostgreSQL cluster. Local fixtures supply probe responses and capture emails. The suite also exercises restart recovery and accessible layouts. [run.py](../e2e/run.py) · [workflows.mjs](../e2e/workflows.mjs) · [E2E_TEST_REPORT.md](../docs/E2E_TEST_REPORT.md)

### 47. What can you claim from the performance measurements?

With 60,000 seeded local observations and four HTTP clients, p95 was about 146 ms for check history and 1.26 s for dashboard reads. The numbers describe that host and workload. Production capacity still needs measurement. [PERFORMANCE_REPORT.md](../docs/PERFORMANCE_REPORT.md#api-results)

### 48. What did the longer stability run reveal?

The 724-second run persisted 298 successful checks and one connection error. A later check of the same monitor succeeded. The unexplained failure kept the zero-failed-probes gate open. [PRODUCTION_CHECKLIST.md](../docs/PRODUCTION_CHECKLIST.md#local-verification)

### 49. Why does the production profile disable scheduling?

The prepared deployment lacks a verified restricted egress boundary. Production refuses to start with scheduling enabled or a nonzero relay port. It also enforces direct PostgreSQL TLS and requires authenticated verified STARTTLS for SMTP mode. [ProductionConfiguration.java](../backend/src/main/java/com/vigil/ProductionConfiguration.java) · [DEPLOYMENT_GUIDE.md](../docs/DEPLOYMENT_GUIDE.md)

### 50. What would you address before release?

Verify ingress, restricted egress, container build and scan, and hosted database and SMTP behavior first. Then exercise production-sized retention and review framework advisories. The current schema keeps observations until monitor deletion. [PRODUCTION_CHECKLIST.md](../docs/PRODUCTION_CHECKLIST.md) · [DATABASE_DESIGN.md](../docs/DATABASE_DESIGN.md) · [SECURITY_AUDIT.md](../docs/SECURITY_AUDIT.md)
