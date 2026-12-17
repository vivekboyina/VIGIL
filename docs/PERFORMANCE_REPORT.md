# Performance report

Step 17 measured the packaged application against a disposable PostgreSQL database. The client, server, database, and probe relay ran on the same Windows host. The relay answered staged probes over loopback. This environment measures local behavior with a controlled workload.

The host ran Windows build 26300 with 12 logical Intel processors. The packaged server used Java 21.0.13.1, Spring Boot 3.5.16, and PostgreSQL 17.12. Other local verification jobs shared the host during part of the run.

## Load method

- Seed three monitors with 60,000 observations. Each monitor contributes 20,000 observations spaced four seconds apart.
- Introduce cohorts of 25, 100, and 250 due monitors. Each fixture response waits 150 ms at the relay and returns HTTP 204. Count one persisted check per monitor and sample database connections during each cohort.
- After the queue drains, issue five warm-up reads per endpoint and 80 measured reads across four persistent HTTP clients. Measure elapsed wall time through receipt of the response body. Report nearest-rank p50 and p95. This is a closed-loop workload with a fixed client count.

## API results

All 480 measured reads returned HTTP 200.

| Read | p50 (ms) | p95 (ms) | Max (ms) |
| --- | ---: | ---: | ---: |
| Profile | 88.37 | 176.29 | 197.28 |
| Monitor list, 25 per page | 108.81 | 215.71 | 306.68 |
| Monitor check history | 72.28 | 145.53 | 248.06 |
| Monitor analytics | 297.28 | 640.06 | 789.58 |
| Account dashboard | 508.38 | 1,260.91 | 1,636.09 |
| Active incidents, eight per page | 22.72 | 43.14 | 54.86 |

The dashboard had the highest measured latency. It computes account-wide time buckets and an exact P95 across the requested window. The history page fetches a bounded slice using a composite index.

## Scheduler results

| Due monitors | Persisted checks | Peak live probes | Time until completion observed (s) | Peak sampled sessions in the database |
| ---: | ---: | ---: | ---: | ---: |
| 25 | 25 | 6 | 31.78 | 13 |
| 100 | 100 | 8 | 14.86 | 17 |
| 250 | 250 | 8 | 33.20 | 16 |

Each monitor recorded one check. Drain times include scheduler wake-up and the polling delay before completion was observed, with one run per cohort. The connection sample counts all other sessions for the database, including non-pool sessions. PostgreSQL integration tests separately verify that an eight-worker pool with eight queued slots leaves additional work unclaimed until there is capacity.

## Query and resource review

- Dashboard and monitor analytics aggregate counts, latency and percentiles inside PostgreSQL. Pagination for history follows the composite monitor, completion time and ID index. Owner-scoped monitor listing follows the owner, creation time and ID index. Due work uses the partial due-time index and short claims with skipped locked rows.
- `EXPLAIN (ANALYZE, BUFFERS)` for the underlying 25-row history slice used `check_monitor_completed` and read five shared blocks. It took 0.268 ms to execute and 28.144 ms to plan. The measured HTTP request also includes the ownership check, serialization and transport.
- Overview and Analytics use the same cached dashboard result for the same time range. A navigation regression test asserts one dashboard call while the cache entry is fresh.
- The active incident response supplies monitor IDs. The UI looks up names once per distinct monitor through the query cache, with up to eight lookups for an uncached page. The existing response contract constrains reducing this further.
- Hikari caps the application pool at 16 connections. Probe and SMTP advisory locks use auto-commit sessions outside a database transaction during transport. Worker regression tests cover the eight-worker and eight-slot queue caps, saturation, shutdown, released capacity, stale completions and restart recovery. Probe deadline tests cover DNS, connection setup, stalled headers and stream closure.
- Mail integration tests verify concurrent delivery claims, retries, and continued monitoring while the local SMTP fixture stalls or rejects delivery.

These runs provide a local comparison point. Production capacity depends on database size, target latency, network policy and competing workload. Extended resource soak and production-sized retention benchmarks remain open.

Step 19 ran a 12-minute local stability test with recurrent probes. Its results and the remaining target-environment gates are in the [production checklist](PRODUCTION_CHECKLIST.md#local-verification).
