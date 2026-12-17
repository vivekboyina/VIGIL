# Security audit

Step 17 reviewed the Spring Boot API, React client, PostgreSQL access, probe transport, and mail outbox. Verification uses disposable local accounts, databases, and loopback fixtures. Library severity is the advisory rating. Application severity accounts for the routes and features VIGIL exposes.

## Findings and repairs

| Severity | Finding | Resolution |
| --- | --- | --- |
| Critical in tooling | The original npm scan flagged Vitest 3.2.7 and its Tinypool dependency. The affected graph was used by development tooling. | Vitest 4.1.12 accepts Vite 7 and the project's Node.js version and removes Tinypool. The repeat npm audit reported zero advisories. |
| Critical to moderate at library level | The packaged baseline contained advisory matches in Tomcat, Jackson, pgJDBC, and Log4j API. Several require optional protocols or data binding modes. Jackson parses API input during normal operation. | Updated the Boot-managed versions to Tomcat 10.1.63, Jackson 2.21.10, pgJDBC 42.7.15, and Log4j API 2.25.6. |
| Medium | Field validation ran after JSON parsing. The application lacked a total JSON-body limit at that point. | MVC now checks declared length and reads at most 16 KiB plus one byte before decoding. Oversized bodies receive a redacted 413 problem response. Regression cases cover the limit and excess input with and without a declared length. |
| Configuration-dependent | Application checks verify approved address selection and pinning. The installed relay and deployment firewall determine the outbound routing boundary. | A missing relay blocks checks before DNS resolution. Local fixtures verify refusal and pinning. Production relay isolation, destination ACLs, and direct egress controls require environment-specific verification. |

The dependency review used the [Tomcat 10.1 advisories](https://tomcat.apache.org/security-10.html), [Jackson Core advisory](https://github.com/advisories/GHSA-7hhh-6rmp-j9qf), [pgJDBC security notes](https://jdbc.postgresql.org/security/), [Log4j API advisory](https://github.com/advisories/GHSA-qv9r-c865-cp47), [Vitest mocker advisory](https://github.com/advisories/GHSA-qxg6-89mg-rqv8), and [Tinypool advisory](https://github.com/advisories/GHSA-85c8-ppgw-ccpr).

## Controls checked

| Control | Evidence |
| --- | --- |
| Authentication and expiry | Spring Security allows the specified public health and authentication routes. Protected routes require the user scope and verify the HS256 signature, issuer, audience, UUID subject, issuance, and expiry. Browser credentials live in memory. Logout or expiry clears the query cache. |
| Passwords and abuse prevention | BCrypt cost 12 consumes a domain-separated SHA-384 prehash to handle the API's 12–128 character inputs within BCrypt's byte limit. The absent-account path still performs a dummy hash check. Fixed-window limits allow ten attempts per normalized account and 30 per socket peer, with bounded maps. |
| Ownership | Integration tests cover foreign monitor reads, updates, deletes, pause and resume, nested check and incident history, and per-monitor analytics. Profile, dashboard, monitor lists and active incidents derive scope from the authenticated principal. Cursor signatures bind to the account and query scope. |
| Outbound probes | Controlled tests cover mixed DNS answers, DNS rebinding, private and special-use destinations, numeric SOCKS pinning, redirect refusal, TLS hostname validation and connection and overall deadlines. A single-use loopback proxy handles the request and the client discards the body after headers. |
| CORS, CSRF and browser rendering | A single configured origin can use the bearer API. CORS credentials are disabled. Spring Security disables CSRF for the stateless bearer flow. React renders monitor names and errors as text. SMTP templates HTML-escape monitor names. |
| SQL and input handling | Owner predicates, window bounds, and cursor positions use bound parameters. Sort order and the optional monitor predicate are fixed server fragments. DTO tests cover malformed JSON, unknown fields and input bounds. |
| Secrets and errors | Deployment configuration supplies signing, database and mail secrets. Tests cover write-only password fields, sanitized errors and logs, and missing, short or malformed signing keys. Browser local storage contains appearance preferences. |
| Failure boundaries | A missing key fails signing-key initialization. A missing relay blocks the probe. SMTP failures affect delivery state while monitoring continues. |

## Verification results

- The baseline passed 191 backend tests and 21 frontend tests. The final packaged build passed 197 backend tests, including 84 PostgreSQL integration tests, and 22 frontend tests. TypeScript, ESLint, and both production builds passed.
- Backend verification used `.\mvnw.cmd "-Dtest=*Tests,*IT" clean package` from a clean staging copy against disposable PostgreSQL. Frontend verification used `npm run test -- --no-file-parallelism`, `npm run typecheck`, `npm run lint`, and `npm run build`.
- The executable JAR contains the four patched library versions listed above. Those versions satisfy the published fixes for the 20 baseline OSV advisories on patched libraries. The three remaining baseline findings match the Spring Framework artifacts discussed below. A repeat OSV scan could not resolve the service hostname in the current shell. The final npm audit reported zero known advisories.
- Chrome passed protected navigation, login and logout, a real 20-second JWT expiry, owner isolation, the CORS allowlist, monitor management, incident recovery, and service-outage handling against the packaged builds. Axe and overflow checks passed on desktop light and mobile dark layouts. The packaged server also exited at startup when the signing key was empty, with an error that reported the required key length.
- A format scan of application source, documentation and the example environment found zero matches for private-key headers and the selected cloud, GitHub and payment credential formats.

## Remaining exposure

The Spring Framework matches concern XSLT views, server-sent view fragments, and HTML rendering via EscapedErrors. The application serves JSON and exposes none of those features. Reviewed Spring Security advisories concern unused matcher property-editor binding, reactive login, WebAuthn, and RSocket. Maven Central listed Spring Framework 6.2.19 and Spring Security 6.5.11 as the latest public releases in those branches. A supported framework upgrade remains a maintenance item. [XSLT advisory](https://spring.io/security/cve-2026-47884/) · [SSE advisory](https://spring.io/security/cve-2026-47890/) · [EscapedErrors advisory](https://spring.io/security/cve-2026-59281/) · [Spring Security advisories](https://spring.io/security/)

The API accepts a valid bearer token until expiry. Browser logout clears the local token. Rate limits apply per instance and use the socket peer, so a reverse proxy can put several clients in one source bucket. Deployment verification still covers ingress resource limits, proxy behavior, TLS, and relay firewall boundaries. [OWASP session guidance](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html) · [OWASP SSRF guidance](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html)

## Step 19 advisory follow-up

The pending OSV rescan completed on December 14, 2026 against all 79 libraries in the executable Maven JAR. It returned the same three findings for Spring Framework 6.2.19 on EscapedErrors, server-sent view fragments and XSLT views. Keep the framework support and remediation decision in the target deployment review. [Production checklist](PRODUCTION_CHECKLIST.md) · [OSV API](https://google.github.io/osv.dev/api/)
