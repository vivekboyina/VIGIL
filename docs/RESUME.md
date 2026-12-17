# Résumé descriptions

**VIGIL | API Monitoring and Reliability Platform**  
Full-stack project | Java 21, Spring Boot, PostgreSQL, React, TypeScript

## Short version

- Built a full-stack API monitoring platform with a React dashboard for uptime, P95 latency, incident history, and email alerts, backed by Spring Boot REST APIs and PostgreSQL.
- Designed an eight-worker probe scheduler with bounded queues, PostgreSQL leases, and transaction-safe check and incident updates. Implemented a transactional outbox for retryable email delivery.

## Additional bullets

- Secured a multi-account REST API with Spring Security, JWT bearer authentication, BCrypt, owner-scoped queries, request validation, and DNS-aware probe destination checks.
- Implemented Flyway-managed schema migrations, signed keyset pagination, and PostgreSQL aggregation for uptime and latency analytics.
- Verified account isolation, incident recovery, notification processing, and restart persistence with JUnit, real PostgreSQL integration tests, Vitest, and Playwright.
- Measured 146 ms p95 for check-history reads using four local clients and 60,000 historical check records. Prepared Docker, GitHub CI, and cloud deployment configuration with documented release gates. [Benchmark methodology](PERFORMANCE_REPORT.md) · [Production checklist](PRODUCTION_CHECKLIST.md)

## Project description

VIGIL is a modular Spring Boot application with a React and TypeScript dashboard. It schedules HTTP probes, stores observations in PostgreSQL, detects outage and recovery transitions, and processes notification events with bounded retries. The portfolio includes source-linked technical notes, repeatable local demonstrations, and regression and benchmark evidence. [Architecture](ARCHITECTURE.md) · [End-to-end tests](E2E_TEST_REPORT.md)
