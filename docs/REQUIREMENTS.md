# Product requirements

An authenticated owner manages an independent set of monitors. “Premium” describes dashboard quality. Billing, organizations, agents inside private networks and credentialed probes are outside the initial release.

| ID | Business rule and observable acceptance criterion |
| --- | --- |
| R1 | Register with a unique trimmed, lowercased email and a password of 12–128 characters. Login issues an access token with a configurable lifetime of up to 15 minutes, the default. Invalid credentials return one generic error. Every protected operation rejects expired tokens and conceals another owner's resources. |
| R2 | Create or edit a monitor with a trimmed name of 1–80 characters, a public HTTP(S) URL up to 2048 characters, an interval of 60–86400 whole seconds, one expected status of 200–599, and an email-alert preference. New monitors are enabled and due immediately. Pause and resume are idempotent. Deletion removes the monitor and its dependent records. |
| R3 | Perform one GET per claimed check with redirects disabled. A matching received status produces UP. Any other status, blocked destination, DNS, connection, TLS or deadline failure produces DOWN. Record elapsed milliseconds through final headers or failure using a monotonic clock. Never store response bodies. |
| R4 | The first DOWN opens an incident. Further DOWN results reuse it. The first subsequent UP closes it. Pause, resume and edits preserve open incidents and history. A paused monitor displays PAUSED. An enabled monitor displays its latest accepted outcome, or UNKNOWN before the first result. |
| R5 | For each half-open UTC window, uptime is 100 × UP count / completed count. Include only accepted checks whose completion falls in the window. Empty windows return null. Pauses and missed runs add zero observations. Dashboard uptime weights individual checks equally. |
| R6 | When alerts are enabled at an incident transition, enqueue one email event for that transition to the owner's registered address. Delivery failures leave check results intact. Historical transitions never trigger retroactive mail on preference change. |
| R7 | Dashboard exposes monitor counts by display state, open incident count, windowed uptime and latency history. Users can inspect monitor details, checks and incident timelines, change time windows and perform the full monitor lifecycle with keyboard or pointer. |
| R8 | Public-target and ownership controls fail closed. At most eight probes execute simultaneously per application instance. A probe releases its network resources within a ten-second total deadline. Overload delays work without fabricating checks. |

Edits apply to future checks. Effective edits invalidate in-flight results and make enabled monitors due immediately. Resume is also due immediately. Previous accepted outcomes remain visible with their timestamp until replaced. An incident spans the wall-clock time between its opening and recovery, including intervening pauses.
