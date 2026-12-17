# Deployment guide

**Release status.** The Vercel, Render and Neon files prepare an API-only staging configuration. Public release of VIGIL as a monitor is blocked until the hosting environment can enforce and demonstrate the required egress boundary. The production backend rejects enabled scheduling and a nonzero probe relay port at startup. Local development and test profiles retain scheduled probes. [Architecture](ARCHITECTURE.md)

## Plans and costs

Prices are public USD figures checked December 14, 2026. Usage fees, taxes, region, storage, transfers, email providers, domains and any separately operated relay affect the total.

| Service | Preparation choice | Public pricing and constraints |
| --- | --- | --- |
| Vercel | Pro for the commercial Vite SPA. Keep the frontend on static hosting. | $20/month starting price plus applicable usage and seats. Hobby is free for personal, non-commercial use. [Pricing](https://vercel.com/pricing) · [Hobby terms](https://vercel.com/docs/plans/hobby) |
| Render | One `1c-2g` Docker web service in Oregon. Keep automatic deploys and Blueprint previews off. | $25/month for one continuously running instance, before workspace plan and usage. Hobby workspace is $0 for a single operator. Pro workspace is $25/month. Free web services sleep after 15 idle minutes and block outbound SMTP on ports 25, 465 and 587. Public egress above the included allocation is $0.15/GB. [Compute rates](https://render.com/pricing) · [Workspace plans](https://render.com/changelog/updated-plans-for-render-workspaces) · [Idle behavior](https://render.com/docs/free) · [SMTP restrictions](https://render.com/changelog/free-web-services-will-no-longer-allow-outbound-traffic-to-smtp-ports) · [Bandwidth](https://render.com/docs/outbound-bandwidth) |
| Neon | Direct PostgreSQL 17 endpoint in AWS Oregon. Launch is suitable for the isolated staging budget. Choose production network access controls before selecting a production plan. | Free lists 100 CU-hours, 1 GB storage and 5 GB egress per project. Launch charges $0.106/CU-hour and $0.35/GB-month, with 500 GB included egress per project. Scale lists $0.222/CU-hour and $0.35/GB-month. The illustrative Launch cost at 0.25 CU × 730 hours and 1 GB is $19.70/month. [Pricing](https://neon.com/pricing) · [Region](https://neon.com/demos/regional-latency) |

The illustrative API-only budget is **$64.70/month** for Vercel Pro, one Render `1c-2g` on a Hobby workspace, and the example Neon Launch usage above. For a database IP allowlist, Neon requires Scale and Render offers dedicated egress IPs at $100/month per set on Pro workspaces or higher. Those options would put the example at **$210.87/month** using the same 0.25 CU × 730 hours and 1 GB storage assumption. Destination-side IP allowlists protect database ingress. The monitoring boundary also requires filtering connections originating from the backend and relay. Provider support, the permitted network topology, and mail usage determine the production estimate. Frequent scheduler queries may keep the Neon compute active. Measure actual compute time and check-result growth before estimating retention costs. [Neon IP Allow](https://neon.com/docs/introduction/ip-allow) · [Render dedicated IPs](https://render.com/docs/dedicated-ips) · [Dedicated IP pricing](https://render.com/changelog/add-dedicated-outbound-ips-to-your-workspace) · [Scale to zero](https://neon.com/docs/introduction/scale-to-zero)

## Deployment sequence after approval

1. **GitHub.** Publish the contents of this VIGIL project root to a new private repository on `main`. In a clean GitHub checkout, stage an explicit project file list and review `git diff --cached` before pushing. Keep `.env` files, local logs, disposable databases, dependency caches and build outputs outside version control. Enable MFA, restrict maintainer access, protect `main` with review and the `backend` and `frontend` CI checks, and enable secret scanning and Dependabot where available. Grant Vercel and Render access to this repository only. CI uses per-job credentials and has no deployment secrets. [GitHub branch protection](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches)
2. **Neon.** Create the approved Oregon project and a database named `vigil_db`. Use a dedicated login with permissions to manage the application schema and no project-wide administrative credentials. Copy the **direct** Java endpoint host and secret separately. Use an isolated branch to verify all Flyway migrations and a second startup with unchanged checksums. The direct connection preserves PostgreSQL session-level advisory locks, and the production JDBC configuration uses `sslmode=verify-full` and the JVM trust store. Keep Hikari’s limit of 16 connections per application instance in the capacity calculation. For an always-active database, paid plans allow scale to zero to be disabled. Verify restore and network access restrictions before the production cutover. [Neon Flyway guide](https://neon.com/docs/guides/flyway) · [JDBC TLS](https://jdbc.postgresql.org/documentation/ssl/) · [Neon compute settings](https://neon.com/docs/introduction/scale-to-zero)
3. **Render.** Import the reviewed root `render.yaml` into the authorized workspace. Enter the required values below before applying the Blueprint. Use the paid Docker web service, one instance, and the configured `/api/v1/health/db` readiness check. Render supplies `PORT` and terminates public TLS. The service filesystem is ephemeral. Neon stores all durable application state. Confirm the `onrender.com` HTTPS endpoint and any custom domain, then check all health endpoints and expected redacted error responses. Maintain the disabled probe and scheduler settings while egress verification is open. [Blueprint reference](https://render.com/docs/blueprint-spec) · [Web services](https://render.com/docs/web-services) · [Render TLS](https://render.com/docs/tls) · [Filesystem behavior](https://render.com/docs/faq)
4. **Vercel.** Import the same repository with root directory `frontend`, framework Vite and Node.js 24.x. Build with the checked-in `vercel.json`. Set `VITE_API_ORIGIN` to the actual Render HTTPS origin. Use the exact frontend production origin in Render’s `CORS_ALLOWED_ORIGIN`. Route direct navigation to `/monitors/{id}` through the SPA fallback. Confirm that an unapproved preview origin receives 403 and the production bundle excludes the design preview. Keep any branch previews isolated from production API and database credentials. [Vercel Vite](https://vercel.com/docs/frameworks/frontend/vite) · [Vercel configuration](https://vercel.com/docs/project-configuration/vercel-json)
5. **Mail.** Keep `NOTIFICATIONS_MODE=off` until the approved provider and outbound port 587 pass an authenticated STARTTLS check. Set the SMTP host, authenticated credential and verified sender in Render. Complete the provider’s SPF and DKIM setup and approve a test recipient before a delivery smoke test. Enable `smtp` only after reviewing pending events, because the outbox also attempts existing pending events. A `SENT` row records relay acceptance. Retries reuse the message ID and may duplicate delivery after a lost acknowledgement. Monitor terminal failures. [Outbox behavior](ARCHITECTURE.md#check-lifecycle)
6. **Release gate.** Complete the [production checklist](PRODUCTION_CHECKLIST.md), including the network boundary, image build and scan, target capacity, ingress limits, SMTP and Neon restore. Limit testing to authorized destinations. Record which release image, database branch, plans and controls were approved. Keep the service in staging while any launch blocker remains.

## Environment variables

| Scope | Variable | Value or source |
| --- | --- | --- |
| Vercel build | `VITE_API_ORIGIN` | Render HTTPS origin, without path or trailing slash. Public. |
| Render | `SPRING_PROFILES_ACTIVE` | `production`. Included in the image and Blueprint. |
| Render | `PORT` | Render-provided listener port, normally 10000. |
| Render | `DB_HOST`, `DB_PORT` | Direct Neon hostname from the PostgreSQL 17 branch. Port defaults to `5432`. |
| Render | `DB_USER`, `DB_PASSWORD` | Dedicated database credential. Inject through Render. |
| Render | `JWT_SECRET` | Secure Base64 of at least 32 random bytes. Rotate through secret configuration. A signing-key rotation ends existing sessions. |
| Render | `JWT_EXPIRATION_SECONDS` | `900` by default. Supported range 1–900. |
| Render | `CORS_ALLOWED_ORIGIN` | Exact Vercel production HTTPS origin, without path or trailing slash. |
| Render | `SCHEDULING_ENABLED`, `PROBE_SOCKS_PORT` | `false` and `0` under the current production profile. |
| Render | `NOTIFICATIONS_MODE` | `off` initially. `smtp` after provider verification. Production rejects `mock`. |
| Render, SMTP only | `SMTP_HOST`, `SMTP_PORT`, `SMTP_FROM` | Provider hostname, `587` by default, and verified sender. |
| Render, SMTP only | `SMTP_USERNAME`, `SMTP_PASSWORD` | Provider-issued credentials stored in Render. |
| Render, SMTP only | `SMTP_AUTH`, `SMTP_STARTTLS` | `true` for both. Enforced in production, including certificate hostname verification. |

Use the approved secret manager to generate and store real values. Keep backend values out of the Vercel build environment. Restrict Render dashboard, log and deployment permissions, and roll back to a known image only if it remains compatible with the deployed Flyway schema.

## Local reproduction

```powershell
docker build -t vigil-local ./backend

Push-Location frontend
$env:VITE_API_ORIGIN = 'https://api.example.test'
npm.cmd run build -- --mode cloud --outDir ../e2e/runs/cloud-dist
Remove-Item Env:VITE_API_ORIGIN
Pop-Location

python e2e/production_smoke.py --pg-bin 'C:/Program Files/PostgreSQL/17/bin' `
  --java "$env:JAVA_HOME/bin/java.exe" --jar backend/target/vigil-backend-0.1.0-SNAPSHOT.jar

python e2e/run.py --pg-bin 'C:/Program Files/PostgreSQL/17/bin' `
  --java "$env:JAVA_HOME/bin/java.exe" --soak-minutes 12
```

Use the Maven and browser commands in the [E2E report](E2E_TEST_REPORT.md) with an isolated PostgreSQL test database. The production smoke script requires OpenSSL and a Java 21 JDK. It generates its own PostgreSQL and SMTP fixture certificate and trust store. Both harnesses accept `--pg-client-bin` when client tools are separate. The cloud build rejects missing or non-HTTPS API origins. Keep the cloud export in its separate directory and use a standard `npm run build` for the localhost browser suite.
