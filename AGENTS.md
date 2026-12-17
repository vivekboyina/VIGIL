# VIGIL contributor instructions

These instructions apply throughout this project and to every implementation step.

- Implement only the assigned step. Check existing files and callers before edits. Preserve working behavior, user changes and data. Stop at the step boundary.
- Read the relevant contracts in [the document index](README.md). Change a contract deliberately and reconcile its database, API, UI and test implications in the same change.
- Use Java 21, Maven, root package `com.vigil` and PostgreSQL database `vigil_db`. Keep features in modules with explicit interfaces. Use constructor injection. Keep controllers thin, transactions in application services and persistence details inside adapters.
- Verify dependency compatibility against upstream requirements, the effective Maven dependency tree, frontend peer ranges and lockfile before adopting or upgrading components. Use the Spring Boot BOM for managed dependencies.
- Enforce ownership in every resource query and mutation. Validate external destinations on entry and at connection time. Bound work, timeouts and retries. Keep credentials and signing keys in runtime secret configuration. Redact tokens, URLs containing sensitive data and passwords from logs.
- Use Flyway for schema changes and Hibernate validation at startup. Plan upgrades from the previous released schema. Fix root causes and retain actionable error information.
- Follow [the UI design system](docs/UI_DESIGN_SYSTEM.md). Produce an original, restrained SaaS interface in both themes. Connect visible controls to real actions and data. Include keyboard operation and loading, empty, error and success states.
- After every implementation, execute relevant tests and record commands, results and limitations. Never fabricate results. Investigate failures. Do not advance while an assigned acceptance criterion is unresolved.
