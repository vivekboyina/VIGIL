# Local demo guide

Run one failure and recovery with a real Spring Boot process and PostgreSQL database. The probe fixture supplies deterministic HTTP responses on loopback. The browser shows the checks and incident records written by the backend.

## Automated walkthrough

Use the [E2E setup](E2E_TEST_REPORT.md#reproduce) to package the backend, build the standard frontend, and install Playwright. From the project root, run the following with your local binary paths. The runner creates a disposable database, starts the app and fixtures, runs Chrome, and stops its services. Use `--pg-client-bin` if `createdb` and `psql` live elsewhere.

```powershell
python e2e/run.py --pg-bin 'C:/Program Files/PostgreSQL/17/bin' `
  --java "$env:JAVA_HOME/bin/java.exe" `
  --browser 'C:/Program Files/Google/Chrome/Application/chrome.exe'
```

The report covers nine workflows, including opening and recovering an incident, capturing two emails in the loopback SMTP sink, and confirming persistence after database and application restarts. Run logs and disposable data are under the ignored `e2e/runs/` directory. [Browser workflow source](../e2e/workflows.mjs)

## Walk through the UI

Use the [README quick start](../README.md#run-locally) with a dedicated local database. Keep PostgreSQL and Vite running, and stop the backend with Ctrl+C. Use a fresh local account for the demo so its dashboard reflects just the observations you generate.

1. **Start the probe fixture.** In a separate PowerShell terminal at the project root, run the following and leave the window open. The fixture prints a loopback port. It answers two fixed paths inside its SOCKS connection and never forwards the traffic to the public destination.

   ```powershell
   cd e2e
   @'
   from time import sleep
   from fixtures import FixtureServer, ProbeFixture

   with FixtureServer(ProbeFixture) as relay:
       print(relay.port, flush=True)
       while True:
           sleep(1)
   '@ | python -u -
   ```

2. **Start the backend with scheduling and mock mail.** In the original backend terminal, keep the database and JWT settings. Enter the printed port when prompted and start the JAR from `backend/`.

   ```powershell
   $env:PROBE_SOCKS_PORT = Read-Host 'Loopback fixture port'
   $env:SCHEDULING_ENABLED = 'true'
   $env:NOTIFICATIONS_MODE = 'mock'
   & (Join-Path $env:JAVA_HOME 'bin/java.exe') -jar target/vigil-backend-0.1.0-SNAPSHOT.jar
   ```

3. **Create a monitor.** Sign in as a fresh local account such as `demo@example.test`. Create `Demo API` with `http://8.8.8.8/down`, expected status `204`, interval `86400` seconds, and **Email alerts** checked. The numeric address is part of the fixture contract. Wait for a `503` in Check history and the open incident. Visible monitoring queries refresh every 30 seconds.
4. **Recover the monitor.** Change only the endpoint URL to `http://8.8.8.8/up`. The edit makes the monitor due immediately. Wait for a `204`, check the recovered incident, and inspect Analytics. If your account has exactly these two observations in the selected window, uptime reads 50 percent. Pause and resume after the comparison, since resume triggers another eligible check.
5. **Show persistence and notification processing.** Reload and sign in again to see the stored results. In a dedicated database, the outbox has an opening event and a recovery event for the incident. With mock delivery, each reaches `SENT` without network mail. With Compose, run this from the project root.

   ```powershell
   docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d vigil_db -c "SELECT kind, state, attempts FROM notification_event ORDER BY kind"'
   ```

6. **Stop the demo.** Interrupt the backend and fixture, and stop Vite if you are finished. Run `docker compose stop postgres` from the project root if you started PostgreSQL through Compose. The database volume retains the local observations.

The named fixture endpoints are intended for the configured loopback test relay. If a check returns `BLOCKED_TARGET`, confirm that the backend restarted with the printed relay port and the local profile. If the first check has yet to appear, wait for the refresh cycle and inspect `/api/v1/health/db`. [Fixture source](../e2e/fixtures.py) · [Incident and scheduling rules](ARCHITECTURE.md#check-lifecycle)
