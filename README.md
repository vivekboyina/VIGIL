# VIGIL
[![Verification](https://github.com/vivekboyina/VIGIL/actions/workflows/ci.yml/badge.svg)](https://github.com/vivekboyina/VIGIL/actions/workflows/ci.yml)

**Always watching. Always aware.**

VIGIL is a full-stack API monitoring and incident management platform built with Java 21, Spring Boot, React, and PostgreSQL. It features concurrent health checks, automated incident detection and recovery, uptime analytics, JWT authentication, and email notification workflows.

The project has passed automated GitHub Actions verification, including backend and frontend testing and Docker image builds. Monitoring has been validated using controlled local fixtures. Public monitoring deployment requires a verified restricted network egress configuration.

## Features

- Register and sign in to an owner-scoped workspace. Create, edit, pause, resume, and delete monitors.
- Run scheduled HTTP checks with a ten-second deadline and up to eight concurrent probes per instance.
- Open an incident on the first failure, resolve it on the next success, and queue emails when alerts are enabled.
- Review uptime, P95 latency, and paginated check and incident history in light, dark, or system appearance.

## Screenshots

These design previews use the Step 15 fixture dataset. The running application gets its monitoring data from PostgreSQL through the API.

| Dark overview | Light monitor list |
| --- | --- |
| ![VIGIL overview in dark theme](docs/screenshots/step15/overview-desktop-dark.png) | ![Monitor list with search and status filters in light theme](docs/screenshots/step15/monitors-desktop-light.png) |

[View mobile monitor detail](docs/screenshots/step15/monitor-detail-mobile-light.png) · [Full screenshot gallery](docs/screenshots/step15/README.md)

## Stack and architecture

| Layer | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot 3.5.16, Spring MVC, Spring Security, Spring Data JPA, Java HttpClient, Spring Mail, Maven Wrapper |
| Database | PostgreSQL 17, Flyway, Hibernate, HikariCP |
| Frontend | React 19, TypeScript, Vite, Tailwind CSS, TanStack Query, React Router, Recharts, Lucide |
| Verification | JUnit, Mockito, PostgreSQL integration tests, Vitest, Playwright, axe-core |

The Spring Boot modular monolith uses PostgreSQL for scheduling leases, observations, incidents, and pending mail. A completion writes the check, monitor state, and any incident and outbox transition in one transaction. The mail worker delivers separately.

```mermaid
flowchart LR
    UI[React workspace] --> API[Spring MVC and Security]
    API --> DB[(PostgreSQL vigil_db)]
    Worker[Scheduler and bounded workers] -->|Claim and complete checks| DB
    Worker -->|Pinned probe| Relay[Restricted SOCKS5 relay]
    Relay --> Target[Authorized public HTTP endpoint]
    DB -->|Outbox events| Mail[Notification worker]
    Mail --> SMTP[SMTP relay]
```

```mermaid
erDiagram
    app_user ||--o{ monitor : owns
    monitor ||--o{ check_result : records
    monitor ||--o{ incident : experiences
    incident ||--o{ notification_event : queues
```

Flyway runs V1 and V2 at startup, and Hibernate validates the schema. The REST API under `/api/v1` covers profiles, monitors, checks, incidents, and analytics. Health, registration, and login are public. [Database design](docs/DATABASE_DESIGN.md) · [Full REST API](docs/API_DESIGN.md) · [Check lifecycle](docs/ARCHITECTURE.md#check-lifecycle)

## Run locally

Use JDK 21 selected by `JAVA_HOME`, Node.js 24 or 22.13+ on the 22.x line, and Docker Compose with a running Linux container engine. Maven Wrapper downloads Maven on first use. You can also use a dedicated PostgreSQL 17 instance with a role that owns `vigil_db`.

### 1. Configure PostgreSQL

From the project root, copy `.env.example` to `.env` once. Set a private random alphanumeric `DB_PASSWORD` and use plain, unquoted values. For an existing PostgreSQL instance, supply its connection settings and skip the Compose command. Reuse the initial password for an existing Compose volume unless you update the database role separately.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
notepad .env
Get-Content .env | ForEach-Object {
    if ($_ -match '^(DB_HOST|DB_PORT|DB_USER|DB_PASSWORD|SERVER_PORT|JWT_SECRET)=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
if (-not $env:DB_PASSWORD) { throw 'Set DB_PASSWORD in .env before starting PostgreSQL.' }
if (-not $env:JWT_SECRET) {
    $vigilKey = New-Object byte[] 32
    $vigilRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $vigilRandom.GetBytes($vigilKey) } finally { $vigilRandom.Dispose() }
    $env:JWT_SECRET = [Convert]::ToBase64String($vigilKey)
}
$env:SERVER_ADDRESS = '127.0.0.1'
$env:SCHEDULING_ENABLED = 'false'
$env:NOTIFICATIONS_MODE = 'off'
docker compose up -d --wait postgres
```

### 2. Start the API

Run in the same PowerShell session. On Linux, export the same settings, set a Base64 key of at least 32 random bytes, and use `sh ./mvnw`, `"$JAVA_HOME/bin/java"`, and `npm` for the respective Windows commands.

```powershell
cd backend
.\mvnw.cmd clean package
& (Join-Path $env:JAVA_HOME 'bin/java.exe') -jar target/vigil-backend-0.1.0-SNAPSHOT.jar
```

`/api/v1/health`, `/api/v1/health/db`, and `/actuator/health` should return 200 at `http://127.0.0.1:8080`. Use your configured `SERVER_PORT` if it differs. Database health returns 503 if PostgreSQL becomes unavailable.

### 3. Open the dashboard

In another terminal at the project root, run the following and open the URL printed by Vite.

```powershell
cd frontend
npm.cmd ci
npm.cmd run dev
```

Vite proxies `/api/v1` to `http://127.0.0.1:8080`. Set `VIGIL_DEV_API_TARGET` before running Vite when using a different API port. Register a local account and sign in. This quick start disables scheduling. The [demo guide](docs/DEMO_GUIDE.md) shows how to run scheduled checks against a loopback fixture and observe an incident open and recover. To stop the quick start, interrupt both app processes and run `docker compose stop postgres` from the project root.

## Verification and limits

The December 15, 2026 regression passed **209 backend tests**, including 84 PostgreSQL integration tests, **22 frontend tests**, and **nine Chrome workflows**. Maven packaging, TypeScript, ESLint, and both frontend builds passed. A local production-profile run also verified PostgreSQL TLS, Flyway restart consistency, and authenticated STARTTLS delivery to a loopback mail sink. [Final regression record](docs/E2E_TEST_REPORT.md#step-20-regression)

With a dedicated test database, run `.\mvnw.cmd "-Dtest=*Tests,*IT" clean package` from `backend/`. From `frontend/`, run `npm run test -- --no-file-parallelism`, `npm run typecheck`, `npm run lint`, and `npm run build`. The [E2E report](docs/E2E_TEST_REPORT.md) documents Playwright and its isolated database.

With 60,000 historical checks and four local clients, Step 17 measured p95 at **146 ms** for check history, **640 ms** for monitor analytics, and **1.26 s** for the account dashboard. Step 19's 12-minute local stability run recorded 298 successful probes and one connection failure followed by recovery. The Docker image build has passed locally and on GitHub Actions. Deployed egress boundary verification and live provider checks remain release gates. The production profile rejects enabled probes while the egress boundary is unresolved. [Benchmark results](docs/PERFORMANCE_REPORT.md) · [Advisory findings](docs/SECURITY_AUDIT.md) · [Release gates](docs/PRODUCTION_CHECKLIST.md)

## Project documents

| Topic | Documentation |
| --- | --- |
| Development and design | [Contributor instructions](AGENTS.md), [Requirements](docs/REQUIREMENTS.md), [Roadmap](docs/ROADMAP.md), [UI design system](docs/UI_DESIGN_SYSTEM.md) |
| Implementation | [Architecture](docs/ARCHITECTURE.md), [Database design](docs/DATABASE_DESIGN.md), [REST API](docs/API_DESIGN.md), [Technical concepts](docs/TECHNICAL_CONCEPTS.md) |
| Verification | [Testing strategy](docs/TESTING_STRATEGY.md), [E2E report](docs/E2E_TEST_REPORT.md), [Security audit](docs/SECURITY_AUDIT.md), [Performance report](docs/PERFORMANCE_REPORT.md) |
| Deployment preparation | [Deployment guide](docs/DEPLOYMENT_GUIDE.md), [Production checklist](docs/PRODUCTION_CHECKLIST.md) |
| Demonstration and interviews | [Demo guide](docs/DEMO_GUIDE.md), [50 interview questions](docs/INTERVIEW_PREPARATION.md), [Résumé descriptions](docs/RESUME.md) |
