# End-to-end test report

## Test environment

The browser suite uses the packaged Spring Boot application, the React production bundle served by Vite preview, and a fresh local PostgreSQL cluster. The December 14, 2026 run used Windows build 26300, Java 21.0.13.1, PostgreSQL 17.12, Node.js 24.20.0, Python 3.11, Chrome 158.0.8127.108, Playwright Core 1.66.0 and axe-core 4.14.1.

The harness initializes its own database on a loopback address and creates temporary credentials. A loopback SOCKS fixture answers two synthetic HTTP paths with 503 and 204 inside the relay connection. A loopback SMTP sink accepts only `@example.test` recipients and captures MIME messages. Browser requests are restricted to the two local application origins. The runner stops its processes and keeps the disposable database, test-only SMTP snapshots and logs under the ignored `e2e/runs/` directory for diagnosis.

## Reproduce

Use Java 21, Node.js 24 or a supported 22.x release, Python 3.11 or newer, PostgreSQL tools and a local Chrome or Chromium executable. Run the Maven suite from `backend/` with `DB_HOST`, `DB_PORT`, `DB_USER` and `DB_PASSWORD` pointing to your dedicated integration-test PostgreSQL database named `vigil_db`. The browser harness provisions a separate cluster and sets its own database credentials and signing key.

```powershell
Push-Location backend
.\mvnw.cmd "-Dtest=*Tests,*IT" clean package
Pop-Location

Push-Location frontend
npm.cmd ci
npm.cmd run test -- --no-file-parallelism
npm.cmd run typecheck
npm.cmd run lint
npm.cmd run build
Pop-Location

Push-Location e2e
npm.cmd ci
Pop-Location

python e2e/run.py --java "$env:JAVA_HOME/bin/java.exe" `
  --pg-bin 'C:/Program Files/PostgreSQL/17/bin' `
  --browser 'C:/Program Files/Google/Chrome/Application/chrome.exe'
```

If the PostgreSQL server and client binaries are in separate directories, pass `--pg-client-bin` for `createdb` and `psql`. Use `--jar` for a Maven artifact outside `backend/target/`. On Linux use `sh ./mvnw`, `npm`, and local binary paths.

## Verification

The backend suite passed 197 tests, including 84 PostgreSQL integration tests. The frontend suite passed 22 tests. TypeScript, ESLint, Maven packaging and the Vite production build passed. The packaged dependencies retained the Step 17 Jackson, Tomcat, pgJDBC and Log4j patches. Vitest remains at 4.1.12. The suites reran the prior validation, ownership, JWT, safe probe, queue, and shared dashboard cache regression tests.

## Browser scenarios

The final run passed all nine workflow scenarios with zero failures. Chrome recorded no uncaught page errors, unexpected failed requests or unexpected HTTP responses. The intentional browser failures were one invalid login response, one monitor validation response and five Vite proxy responses during the backend outage. Direct API assertions also confirmed the expired-token 401, foreign-resource 404s, oversized-body 413 and unavailable-database 503.

| Scenario | Assertion |
| --- | --- |
| Authentication and request handling | Protected routes redirect to login. Registration and profile reads succeed. Invalid credentials return 401. A real 25-second JWT expires in Chrome and the API rejects it. A large JSON request returns 413. CORS allows only the configured cross-origin site. |
| Monitor management | The keyboard opens and dismisses the creation dialog. The form maps a rejected URL to the URL field. Creation, editing, pause, resume, search, state filtering and deletion work through the API. The UI reports success and shows empty states. |
| Check history, incidents and email | The real scheduler persists a 503 and a 204. The first opens an incident and the second resolves it. The SMTP sink receives one multipart message per transition. Both outbox rows have one attempt and reach `SENT`. |
| Dashboard and analytics | The initial loading indicator precedes real data. A fresh dashboard cache avoids a second request on navigation. Dashboard counts and an hourly chart row match the API. Range selection, check-history cursors and the resolved incident view work. |
| Ownership and appearance | A second account sees an empty dashboard and receives 404 for the first account's monitor, history, incidents, analytics and update. The appearance preference persists across reload. Logout returns the browser to sign-in. |
| Outages and restart | Stopping PostgreSQL returns 503 for database health while Spring Boot is still running. Restarting PostgreSQL restores the pool. Stopping Spring Boot shows the browser error state. After restart, Retry succeeds and the database retains monitor history, incident identity and sent notifications. |
| Accessibility and browser diagnostics | Axe and overflow checks cover desktop light and dark, 768 px dark, and 320 px dark and light. The run audits uncaught browser errors, failed requests and unexpected HTTP responses, with expected errors from authentication, validation and deliberate outages. |

The first browser run reached and passed restart recovery, then timed out because the test targeted the desktop navigation at 768 px. The deletion flow now opens the responsive drawer at that width.

## Deployment limits

The local application passed the release checks for Step 18. Deployment readiness remains conditional on the target-environment checks below.

This suite covers headless Chrome and automated WCAG A/AA and overflow checks on representative pages. Other browser engines and manual assistive-technology testing remain outside this run. The local SMTP sink verifies application delivery to an accepting relay. Hosted mail routing and deliverability, deployed ingress TLS and limits, and isolated relay/firewall policies require target-environment checks. For the later Java advisory rescan, see the [security audit](SECURITY_AUDIT.md#step-19-advisory-follow-up).

## Step 20 regression

On December 15, 2026, the full Maven run passed 209 tests, including 84 PostgreSQL integration tests, and packaged the executable JAR. Vitest passed all 22 tests. TypeScript, ESLint, and the standard and cloud Vite builds passed. Chrome passed all nine workflows, including the accessibility and overflow checks and the blocked internal preview route.

The packaged production profile passed verified PostgreSQL TLS, unchanged Flyway checksums across restart, persisted login, health and CORS checks, and an authenticated STARTTLS delivery to the local fixture. It refused startup with a missing JWT, database or SMTP secret, a plaintext CORS origin, unverified egress, or mock mail mode. Compose configuration validation passed. This host still lacks a running Linux Docker engine. Application tests used a disposable native PostgreSQL 17.12 instance. [Deployment gates](PRODUCTION_CHECKLIST.md)
