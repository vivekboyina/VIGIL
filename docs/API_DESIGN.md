# REST API contract

Prefix every path below with `/api/v1`. Use JSON, camelCase fields, UUID strings and UTC RFC 3339 instants. Health, registration and login are public. Derive ownership from the JWT subject for protected routes. Foreign and missing IDs both return 404, including nested list routes.

Spring Boot Actuator also exposes public `GET /actuator/health` outside the `/api/v1` prefix. Health response bodies omit internal component details.

| Method and path | Request | Successful response |
| --- | --- | --- |
| GET /health | — | 200 {application, status} when UP, otherwise 503 with the same fields |
| GET /health/db | — | Public database reachability. 200 {"status":"UP"} or 503 {"status":"DOWN"}. Both responses omit connection details. |
| POST /auth/register | email, password | 201 User |
| POST /auth/login | email, password | 200 {accessToken, tokenType, expiresIn}. Type Bearer, default lifetime 900 seconds |
| GET /me | — | 200 User |
| POST /monitors | MonitorInput | 201 Monitor and Location |
| GET /monitors | Pagination | 200 page of Monitor |
| GET /monitors/{id} | — | 200 Monitor |
| PATCH /monitors/{id} | One or more MonitorInput fields | 200 updated Monitor |
| PUT /monitors/{id}/pause | — | 200 Monitor |
| PUT /monitors/{id}/resume | — | 200 Monitor |
| DELETE /monitors/{id} | — | 204, empty body |
| GET /monitors/{id}/checks | Pagination, window | 200 page of Check |
| GET /monitors/{id}/incidents | Pagination | 200 page of Incident |
| GET /incidents/active | Pagination | 200 page of the caller's open incidents across monitors |
| GET /monitors/{id}/analytics | Window | 200 Analytics |
| GET /dashboard | Window | 200 {asOf, counts, openIncidentCount, analytics} |

**Representations**

- User contains id and email. MonitorInput requires name, url, intervalSeconds and expectedStatus at creation. alertsEnabled defaults to false. PATCH preserves omitted fields. Reject nulls, unknown input fields, invalid destinations and values outside [R2](REQUIREMENTS.md).
- Monitor contains id, all MonitorInput fields, enabled, state, lastCheckedAt, createdAt and updatedAt. State is UNKNOWN, UP, DOWN or PAUSED. lastCheckedAt is nullable.
- Check contains id, startedAt, completedAt, durationMs, outcome, statusCode, failureReason, targetUrl and expectedStatus. Outcome is UP or DOWN. Reasons are STATUS_MISMATCH, BLOCKED_TARGET, DNS_ERROR, CONNECTION_ERROR, TLS_ERROR or TIMEOUT. A successful check has a null reason.
- Incident contains id, monitorId, openedAt, recoveredAt, openingReason and durationMs. A null recoveredAt means the incident is open. Duration is elapsed wall-clock milliseconds from opening to recovery or to the request's database time for an open incident. Active incidents include open incidents on paused monitors.
- Window parameters from and to must appear together. Default to the preceding 24 hours. Require RFC 3339 bounds with from < to and a span ≤ 30 days. Membership uses completion time in [from, to). Dashboard counts (one integer per display state) and openIncidentCount reflect the current snapshot at asOf, independent of the window.
- Analytics and each bucket contain from, to, totalChecks, upChecks, downChecks, uptimePercent, avgDurationMs, minDurationMs, maxDurationMs and p95DurationMs. Analytics also contains buckets. Split the window into consecutive one-hour buckets anchored at from, clipping the last at to. Uptime is successful checks divided by total checks, expressed as a percentage. Account uptime weights each recorded check equally across monitors. Latency metrics use elapsed time for all recorded attempts, including failures. P95 uses the continuous percentile. Percentages, averages and P95 round to two decimal places after aggregation. Empty windows and buckets have zero counts and null rates and latencies.
- Paginated responses contain items and nextCursor (null at end). limit defaults to 25, range 1–100. Order descending by createdAt (monitors), completedAt (checks) or openedAt (incidents), then id descending. Opaque cursor binds to owner, route and effective window. Continue with the original window, including when it was defaulted.

The monitor list uses an owner-bound, signed cursor based on the last returned creation timestamp and UUID. Send it as `cursor` on the next request. The order is fixed and the previous row may be deleted between requests. A malformed, altered or foreign cursor returns 400. Rotating the signing key invalidates existing cursors.

Check history uses a signed cursor bound to the owner, monitor and effective window. Its position is the last returned completion timestamp and check UUID. The next request can omit from and to to reuse the cursor's window. Supplying a different window returns 400.

Incident pages are ordered by openedAt descending, then id descending. History cursors bind to the owner and monitor. Active cursors bind to the owner and active route.

New monitors are enabled and due immediately. An effective PATCH clears the active check claim and makes an enabled monitor due immediately. Pause clears the claim and due time. Resume makes a paused monitor due immediately. Repeating either action preserves the current schedule. Previous check results and incidents survive edits, pause and resume.

**Errors and contract evolution**

Create and PATCH accept JSON numbers for integer fields and JSON booleans for flags. PATCH rejects an empty object and explicit nulls. Only supplied fields change. Dashboard count keys are `unknown`, `up`, `down` and `paused`. Monitor search and state filters are client-side operations over bounded batches of API pages.

Invalid JSON returns code `INVALID_JSON`. Bean validation failures return `VALIDATION_FAILED` and a field-to-message map. An empty PATCH uses the key `body`. Explicit invalid requests, missing resources and conflicts use `INVALID_REQUEST`, `NOT_FOUND` and `CONFLICT`. Unexpected failures return a generic 500. Error bodies omit rejected values and exception text.

Errors use application/problem+json with type, title, status, detail, code and optional fieldErrors mapping field names to messages. The API uses 400 for invalid fields, windows or cursors, 401 for invalid credentials or tokens, 404 for inaccessible resources, 409 for duplicate normalized email and 429 with Retry-After for throttling. Health endpoints use redacted status responses. Treat this Markdown contract and the controller tests as the API reference. A served OpenAPI document is still pending. Review breaking changes before changing v1.

JSON request bodies have a 16 KiB total limit, including when the client omits Content-Length. Larger bodies return 413 with `PAYLOAD_TOO_LARGE`.

Protected requests use the `Authorization: Bearer <accessToken>` header. Missing or invalid authentication returns `401 UNAUTHORIZED` with `WWW-Authenticate: Bearer`. A valid token without the user scope returns `403 FORBIDDEN`.
