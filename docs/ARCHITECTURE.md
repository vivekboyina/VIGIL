# Architecture

VIGIL is a modular monolith under `com.vigil`. Local Vite proxies API requests to Spring Boot on the same browser origin. The prepared cloud configuration uses separate HTTPS origins and exact-origin CORS. PostgreSQL is the durable authority for schedules, claims, observations and pending mail. [Deployment guide](DEPLOYMENT_GUIDE.md)

```mermaid
flowchart LR
    UI[React client] --> API[Spring MVC and Security]
    API --> Identity[Identity]
    API --> Catalog[Monitors]
    API --> Reads[Reporting]
    Tick[Spring Scheduler] --> Checks[Checking]
    Checks --> Proxy[Restricted egress proxy]
    Proxy --> Target[Public HTTP service]
    Checks --> Inc[Incidents]
    Inc --> Out[Notification outbox]
    Out --> Mail[Spring Mail worker]
    Mail --> SMTP[SMTP relay]
    Identity --> DB[(vigil_db)]
    Catalog --> DB
    Reads --> DB
    Checks --> DB
    Inc --> DB
    Out --> DB
```

## Module boundaries

Organize by feature: identity, monitors, checking, incidents, notifications and reporting. Within each, API adapters translate DTOs, application services orchestrate use cases, domain logic defines transitions, and infrastructure implements ports using Spring Data JPA, Hibernate, Java HttpClient or Spring Mail. Inject ports through constructors. Checking calls the monitor scheduling interface and the incident transition interface. Incidents call a notification enqueue port. Reporting owns read projections and filters by authenticated owner. Keep JPA entities private to their module.

## Check lifecycle

1. The fixed-delay scheduler checks capacity each second. Its fixed executor runs at most eight workers and queues at most eight attempts. An attempt selects the oldest enabled due row with an absent or expired claim using `FOR UPDATE SKIP LOCKED`, ordered by due time and ID. Workers claim rows when they start. A full pool leaves remaining work due in PostgreSQL. A UTC `Clock` backed by PostgreSQL supplies production time.
2. Commit a unique claim token and its 30-second expiry before invoking the probe. A PostgreSQL advisory session lock on an auto-commit connection guards the live probe, including when a monitor edit or pause invalidates the claim. The lock holds no transaction during network I/O. HikariCP permits sixteen connections per application instance so eight live probe sessions leave capacity for API and claim transactions. Expired leases are eligible again on restart.
3. Lock the monitor again. Accept only an enabled row with the same unexpired claim token. In one transaction, append the check, update display outcome, clear the claim and schedule completion time plus interval. The first accepted DOWN opens an incident. The first subsequent UP recovers it. For either transition, an enabled alert preference creates a pending outbox event for the owner's registered address in the same transaction. The monitor row lock, claim token and uniqueness constraints prevent duplicate results, open incidents and transition events. Skip missed intervals. An unexpected check failure leaves the lease to expire and later ticks can select other eligible rows.
4. Shutdown stops submissions, drops queued attempts that own no lease, and gives running workers fifteen seconds to complete. It then interrupts remaining workers and waits up to five more seconds. A crash or interrupted check can leave an uncommitted result with an outstanding lease, which becomes eligible on expiry.
5. A dedicated mail thread leases due outbox events in short PostgreSQL transactions using `FOR UPDATE SKIP LOCKED`. It holds a per-event advisory lock during SMTP, outside the transaction, and acknowledges by lease token. The one-minute lease outlasts the configured SMTP connect, read and write timeouts. The session lock also prevents reclaim while the original worker holds it. Retry after 1, 5, 15 and 60 minutes and mark a fifth failure terminal. Workers reclaim abandoned leases and preserve the attempt count. A lost SMTP acknowledgement or a crash before recording success can duplicate delivery. Each event has a stable Message-ID. Operations can query delivery counts by state.

## Security and operation

- Spring Security validates HS256 bearer JWTs against a configured key, issuer, audience, UUID subject, issuance time and expiry. The user scope authorizes protected routes. Store passwords using BCrypt cost 12 over a domain-separated SHA-384 prehash so the full 12–128 character range fits BCrypt's byte limit. Registration and login share a per-minute limit of 30 accepted attempts per socket peer and 10 per normalized account on each instance. A reverse proxy is the socket peer unless deployment explicitly supplies a trusted client address. Restrict CORS to the configured deployment origin. Serve over TLS. Keep the token in browser memory. Logout clears it locally. Refresh or expiry requires login again.
- Parse the complete URI at create/edit. Permit only HTTP on port 80 and HTTPS on port 443 (implicit or explicit). Reject userinfo, fragments, ambiguous authorities, noncanonical IP encodings and nonpublic IP literals. Validate all resolved IPv4/IPv6 addresses, including mapped addresses. Reject any nonpublic or special-use answer.
- Revalidate targets at execution. The app resolves and validates the DNS answers and sends an approved numeric address to the relay. TLS verifies the original hostname. The client disables redirects and the single-use proxy provides no direct-network fallback. The deployment firewall must deny private networks and metadata destinations.
- Give resolution, proxy negotiation, TLS and receipt of headers a single ten-second budget with a three-second connection cap. Cancel on deadline and close the body stream immediately after headers. Isolate probes from SMTP and database traffic.
- Check rows retain their IDs, outcomes and timestamps. Notification warnings identify the event, attempt and error class. Scheduler lag, active probes and outbox age still need deployment instrumentation. Supply DB, JWT and SMTP credentials through deployment secrets.

### Probe transport

The probe checks every answer supplied by the system resolver and then pins the outbound connection to one approved numeric address. A single-use, loopback-only HTTP proxy sends a SOCKS5 numeric CONNECT to the deployment's dedicated relay. Java HttpClient uses the original URL through that proxy. HTTP retains the original Host header. HTTPS retains its TLS hostname and certificate verification. The bridge caps transfer at 128 KiB per direction, and the client closes the response stream after headers.

The relay must live on a trusted, pod-local or host-isolated loopback interface. Restrict its outbound traffic to TCP ports 80 and 443 at public destinations and deny private, loopback, link-local, special-use, metadata and organization-specific ranges at the firewall. Limit direct backend egress to required infrastructure, including the database and approved DNS resolver. The probe never dials a target directly. A missing relay port or rejected tunnel fails the check. Deployment firewall enforcement must be verified in the environment that runs the relay.

Each probe bounds the time it waits for the system resolver. On expiry it cancels the lookup and opens no target socket. A native lookup that outlives cancellation retains its resolver slot until it exits. The relay connection and tunnel handshake share a three-second cap within the ten-second probe deadline.

## Compatibility baseline

The implementation uses Java 21, Spring Boot 3.5.16 and Maven 3.9.16 through the wrapper. The [REST contract](API_DESIGN.md) documents the controllers. [Spring Boot requirements](https://docs.spring.io/spring-boot/3.5/system-requirements.html) · [Maven Wrapper properties](../backend/.mvn/wrapper/maven-wrapper.properties)

Maven uses the Boot-managed dependency set with the documented security patch overrides. The frontend locks its dependency graph in `package-lock.json`. [Backend POM](../backend/pom.xml) · [Frontend lockfile](../frontend/package-lock.json) · [Security audit](SECURITY_AUDIT.md)
