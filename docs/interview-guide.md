# Interview guide

Project-specific questions and answers for API Probe. Every answer refers
to the actual implementation and measured results — no invented features
or numbers. Companion: [architecture.md](architecture.md),
[database.md](database.md), [learning-guide.md](learning-guide.md),
[benchmark-results.md](benchmark-results.md).

---

### 1. Why did you build API Probe?

To learn the full request lifecycle by building the tool instead of just
using one: a browser UI that sends a request *specification* to my own
Spring Boot backend, which executes it with Java's `HttpClient`,
measures it, runs assertions, and persists sanitized history in SQLite.
Postman hides all of that; this project exposes every step in code I wrote.

### 2. How is API Probe different from Postman?

Scope and visibility. Postman is a multi-user cloud platform with
scripting, runners, monitors and team sync. API Probe is a single-user,
local-only tool (binds to 127.0.0.1): 7 HTTP methods, 4 body types,
4 auth types, 5 assertion types, history/collections/environments —
and ~50 small Java classes I can explain line by line. The value is
educational transparency, not feature parity.

### 3. Why did you select Spring Boot?

Conventions over configuration (`@SpringBootApplication` auto-configures
Tomcat, Jackson, JdbcTemplate), constructor-based dependency injection,
bean validation on DTOs, and MockMvc for testing. It also gave me
`@RestControllerAdvice` for one consistent error contract.

### 4. Why did you select SQLite?

Zero administration for a single-user local tool: one file, no server to
install or secure, trivial backup. WAL mode plus `busy_timeout` handle
the concurrent reader/writer pattern well enough — the 20-worker
benchmark completed 1,000/1,000 executions.

### 5. Why JdbcTemplate instead of Hibernate/JPA?

The schema is four tables with simple CRUD. Explicit SQL in repositories
is readable, teachable and debuggable; an ORM would add entity-state
surprises (lazy loading, detached entities) for no benefit at this
scale. JdbcTemplate still provides parameter binding (injection-safe)
and generated-key handling. Rows map to immutable Java records.

### 6. How does your application execute external HTTP requests?

The browser POSTs a complete request specification (method, URL,
params, headers, body, auth, environment, assertions) as JSON to
`POST /api/requests/execute`. `HttpExecutionService` validates it,
resolves variables, builds the URL/body/auth, then sends it with a
shared `java.net.http.HttpClient` bean configured with redirects NEVER
and a clamped timeout (default 10 s, max 30 s). The body is read as a
stream in 8 KB chunks with a hard 5 MB cap enforced *during* reading.

### 7. Why not use the Fetch API directly for outgoing calls?

Three reasons: CORS (browsers block reading cross-origin responses),
control (timing, size caps, assertions and redaction need a backend
checkpoint), and learning (the point of the project is implementing the
execution engine, not calling it from JS).

### 8. How are query parameters constructed?

`UrlBuilder.appendQueryParams()` appends enabled rows to the base URL,
choosing `?` or `&` based on whether a query already exists, percent-
encoding keys/values with `URLEncoder` (UTF-8), skipping disabled/blank
rows, allowing repeated names, and keeping any `#fragment` last.

### 9. How does authentication work?

Four auth types in `AuthenticationBuilder`: Bearer and Basic add an
`Authorization` header (Basic is base64 of `user:password`); API key adds
a header or query parameter per `ApiKeyLocation`. A manual Authorization
header row plus a selected auth method is rejected as a conflict rather
than guessed. Secret values are collected so `SensitiveDataRedactor`
can scrub them from history.

### 10. How are HTTP response codes handled?

Two different things share the word "response": a target API returning
404/500 is a *successful* execution (`responseReceived=true`,
statusCode=404) — that is the API's answer, not API Probe's error.
Only validation problems become HTTP 4xx from API Probe itself, via
`GlobalExceptionHandler` with `{errorCode, message, timestamp}`.

### 11. How do you measure response time?

`System.nanoTime()` before `send()` and after the body is fully read,
converted to milliseconds. nanoTime because it's monotonic (immune to
clock adjustments) and precise; it covers headers + body, matching what
the user experiences.

### 12. How do you calculate response size?

Bytes actually read from the stream (`responseSizeBytes`), counted in
the same loop that enforces the 5 MB cap — not `String.length()`, which
would undercount multi-byte UTF-8 and miscount binary.

### 13. How do you manage database persistence?

Four tables in `schema.sql`, applied on startup. Repositories use
parameterized JdbcTemplate SQL only; flexible shapes (headers,
assertions, variables) are JSON columns parsed with Jackson; payloads
are stored only when the user opts in. History rows are written
best-effort — a DB failure sets `historyWarning` instead of losing the
response.

### 14. What is dependency injection?

Constructing objects with their collaborators supplied from outside
rather than `new`-ing them internally. Spring's IoC container builds
each `@Service`/`@Repository` once (singleton) and passes dependencies
through constructors — e.g. `HttpExecutionService(HttpClient,
RequestLimits, EnvironmentService, ...)`. Payoff: `AssertionService`
can be unit-tested with `new AssertionService(new ObjectMapper())`, no
container needed.

### 15. Explain your layered architecture.

Controller (HTTP only: paths, status codes, `@Valid` DTOs) → Service
(business rules: execution workflow, secret stripping, pagination) →
Repository (SQL only) → SQLite. DTOs (mutable POJOs) cross the HTTP
boundary; records (immutable) mirror DB rows. Dependencies point
inward; utils are pure static functions with no Spring.

### 16. How does your assertion engine work?

`AssertionService.validate()` runs *before* sending (structural checks:
numeric expected for status/time, field present for JSON field, …) and
fails fast with `INVALID_ASSERTION`. `evaluate()` runs after the
response: five types — `STATUS_EQUALS`, `RESPONSE_TIME_BELOW`,
`BODY_CONTAINS`, `HEADER_EXISTS`, `JSON_FIELD_EQUALS` — each evaluated
independently so one failure never stops the others. JSON comparison is
type-aware (`"42"` ≠ `42`) using `BigDecimal.compareTo`.

### 17. What is SSRF, and how does it apply here?

Server-Side Request Forgery: making a server fetch attacker-chosen URLs.
API Probe is deliberately an "SSRF-shaped" tool — its whole purpose is
fetching user URLs — so it is contained: binds to 127.0.0.1 only, a
filter validates Host/Origin headers (DNS-rebinding defence), schemes
are allowlisted (http/https, no embedded credentials), redirects are
not followed, requests are size/time capped, and secrets are redacted.
It must never be exposed publicly; a public version would need real
authentication, egress allowlists and destination validation (§20).

### 18. How do you protect sensitive credentials?

Secrets exist only in memory during execution. Auth secrets are
stripped before a request is saved to a collection; secret environment
variables are stored with an empty value (real values arrive per-request
in `runtimeVariables`); history goes through `SensitiveDataRedactor`
(known header names + known secret values ≥ 4 chars); nothing secret is
logged; response bodies are not stored by default.

### 19. How do you handle concurrent requests?

Stateless singleton services — per-request data lives in local
variables, so one instance safely serves many Tomcat threads. One shared
thread-safe `HttpClient` (its internal pool handles connections).
SQLite is the bottleneck: WAL allows concurrent readers, writers
serialize, `busy_timeout=5000` makes writers wait instead of failing,
and the Hikari pool is capped at 5 connections. Measured: 20 workers
completed 1,000/1,000, throughput roughly doubled vs. sequential
(129.7 vs 65.2 req/s) while average latency rose (152 ms vs 15 ms).

### 20. How did you benchmark the application?

`benchmarks/benchmark.py` (Python stdlib only): a local mock target, the
packaged JAR on a separate port/DB. Benchmark 1: 1,000 sequential
executions (avg 15.23 ms, p95 31.66 ms, 100% success). Benchmark 2:
1,000 across 20 workers (avg 152.15 ms, p95 327.93 ms, 7.7 s total).
Benchmark 3: 10,000 synthetic history rows, 500 paginated queries
(avg 12.75 ms). A baseline direct-to-target measurement (avg 3.77 ms)
separates API Probe's ≈11.5 ms overhead from target wait. Full numbers
and caveats in `docs/benchmark-results.md`.

### 21. What are the limitations of SQLite here?

One writer at a time (WAL helps readers, not writers), `database is
locked` pressure under many concurrent writes (`busy_timeout` mitigates
to 5 s), no network protocol (multi-machine access needs another DB),
and JSON columns that can't be indexed field-by-field. Fine for one
user; the first thing to replace for a multi-user version.

### 22. What challenges did you encounter?

Real ones from the build log: an initial `?&` bug in URL building
(plurals/fragments); the SQLite data directory had to be created in
`main()` before the Spring context (Hikari opens the file during bean
creation); MockMvc tests initially expected a `GET /environments/{id}`
endpoint that the spec doesn't define (405 — test was corrected, not the
API); the first concurrent benchmark run showed connection-refused from
the *Python mock's* default listen backlog of 5, fixed to 128 in the
script and re-measured honestly rather than reported as app failures.

### 23. What improvements would you make in the future?

Per the spec's out-of-scope list, deliberately excluded now: JavaScript
test scripts/automated run
...[truncated 3989 chars]