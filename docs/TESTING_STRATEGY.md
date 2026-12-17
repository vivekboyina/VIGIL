# Verification strategy

Step 1 verifies documents only. The cases below define implementation acceptance. Use JUnit and Mockito for isolated policy and clock tests, real PostgreSQL in Docker for constraints and locking, and controlled HTTP, DNS, proxy and SMTP fixtures for integration. Drive browser acceptance against the real API with seeded test accounts. Keep test networking isolated from public services.

| Requirement | Test and pass condition |
| --- | --- |
| R1 | Concurrent registration of case variants creates exactly one user. Test password lengths 11, 12, 128 and 129. Reject expired, altered, wrong-issuer and wrong-audience tokens. Exercise each protected operation without a token (401) and each ID-bearing route as a second owner (404). List and dashboard expose zero foreign records. |
| R2 | Round-trip create, retrieve, patch, pause twice, resume twice and delete. Test interval boundaries 59/60/86400/86401 and status boundaries 199/200/599/600. Verify invalid requests leave data intact. Deletion removes all child rows. |
| R3 | Set expected status to 204. Receive 204, 200 and 302 and observe UP, DOWN and DOWN with actual status. A redirect target receives zero requests. Trigger DNS, TLS, transport and timeout failures and check reasons and nullable status. A delayed fixture increases recorded duration. |
| R4 | Commit DOWN, DOWN, UP, UP: exactly one incident opens on the first observation and recovers on the third. Pause during an outage and resume. Assert the same incident remains open until UP. Discard completions of claims invalidated by edit, pause or delete. |
| R5 | A window with three UP and one DOWN reports 75.00%. A check exactly at from counts and one at to is excluded. Empty windows have zero checks and null metrics. For durations of 100 and 300 ms in one bucket expect 200 ms. Across monitors with 1/1 and 0/3 successful checks expect dashboard uptime 25.00%. |
| R6 | With alerts enabled, DOWN, DOWN, UP queues exactly one OPENED and one RECOVERED event. Disabled alerts queue zero events. Roll back a transition and verify zero related outbox rows. Simulate relay failure, retry and lease expiry. Assert terminal failure after five unsuccessful attempts. |
| R7 | From a clean account complete registration, login, creation, edit, pause, resume, detail and delete using only the keyboard. Compare each dashboard count and selected chart bucket to the API. Check loading, empty, error/retry and success. Inspect both themes at 320, 768 and 1280 px with no clipped controls or page overflow. Measure contrast against the design thresholds and verify chart data with a screen reader. |
| R8 | Deny loopback, private, link-local, mapped IPv6 and mixed DNS answers. Change a previously public DNS answer to private before connection and confirm zero forbidden connections. With 100 due monitors observe at most eight live probes per instance. Stall resolution, connect and headers separately and verify cancellation by the ten-second budget using a controlled clock. Confirm a healthy due monitor runs when capacity returns. |

## Integration and regression gates

- Run simultaneous schedulers against PostgreSQL. Reclaim an expired lease, then finish the older worker. Only the current token can commit. Replay a completion after commit and verify counts, incidents and event rows are unchanged.
- Exercise pagination with tied timestamps, a changed window and an invalid cursor. Compare generated OpenAPI operations, status codes, nullability and enum values to [the API contract](API_DESIGN.md).
- Test SMTP acknowledgement loss separately from durable event uniqueness. Record possible duplicate delivery and verify reused Message-ID. Inspect captured logs for passwords, tokens and URL query values.
- At each implementation step, record commands, dependency versions, environment, pass/fail counts and skipped checks with reasons. A failed or unexecuted required check leaves that step open.
