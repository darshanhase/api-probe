# API Probe

A local-first REST API testing tool built with Spring Boot, SQLite and
vanilla JavaScript. It lets you compose HTTP requests, send them through a
Java backend, inspect the response, run assertions against it, and keep the
results in a searchable history.

Java 21 · Spring Boot 3.3.5 · SQLite · Vanilla JavaScript

![API Probe main window](docs/screenshot.png)

## What problem it solves

Browser-based API clients are convenient but hide how a request is actually
built, timed, validated and stored. API Probe rebuilds the core workflow of a
tool like Postman — compose, execute, verify, organise — as a small
single-user application where every layer is visible: controller, service,
repository and database.

Sending requests from the backend rather than the browser also avoids CORS
restrictions and keeps timing, size limits, secret redaction and history in
one place that can be tested.

## Features

- **7 HTTP methods** — GET, POST, PUT, PATCH, DELETE, HEAD and OPTIONS.
- **Request builder** — query parameters, headers, body and authentication.
- **4 body types** — none, JSON (validated before sending), plain text and
  form fields.
- **4 authentication types** — none, bearer token, basic auth and API key
  (header or query parameter).
- **Environment variables** — `{{base_url}}`-style substitution. Secret
  variables are never persisted.
- **5 assertion types** — status equals, response time below, body contains,
  header exists and JSON field equals (supports dotted paths such as
  `data.page`).
- **History** — every execution is recorded with pagination, method/status/URL
  filters and sorting. Records can be opened, replayed or deleted.
- **Collections** — group reusable requests into collections.
- **Response viewer** — pretty/raw body, headers, copy, download and an
  assertion results panel.
- **Swagger/OpenAPI** documentation for all 18 REST endpoints.
- **Safety limits** — outgoing timeouts, a streamed response size cap,
  loopback-only binding and a Host/Origin guard.

## Tech stack

| Layer | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.3.5 (embedded Tomcat) |
| Persistence | SQLite through JdbcTemplate (no JPA) |
| HTTP client | Java built-in `java.net.http.HttpClient` |
| JSON | Jackson |
| Validation | Jakarta Validation |
| API docs | springdoc-openapi / Swagger UI |
| Frontend | HTML, CSS and vanilla JavaScript with the Fetch API |
| Tests | JUnit 5, Mockito, MockMvc and a local Java `HttpServer` mock |
| Benchmarks | Python 3 standard library |

## Architecture

```text
Browser (vanilla JS single page)
        │  fetch() JSON
        ▼
Spring Boot backend ── RequestController ──► HttpExecutionService ──► HttpClient ──► target API
        ▲                                          │
        │                                          ├── AssertionService
        │                                          └── history (sanitized)
Controllers ─► Services ─► Repositories ─► JdbcTemplate ─► SQLite (4 tables)
```

The backend is split into three layers with one responsibility each:
controllers translate HTTP, services hold the rules, and repositories hold
SQL. More detail is in [docs/architecture.md](docs/architecture.md) and
[docs/database.md](docs/database.md).

The database has four tables: `request_history`, `collections`,
`saved_requests` (with `ON DELETE CASCADE`) and `environments`. Flexible
shapes such as headers, assertions and variables are stored as JSON columns.

## Getting started

**Requirements:** JDK 21 and any modern browser. Python 3 is only needed for
the benchmark script.

```bash
# Windows
mvnw.cmd spring-boot:run

# Linux / macOS
./mvnw spring-boot:run
```

Open <http://127.0.0.1:8080>. The SQLite database is created automatically at
`data/apiprobe.db` on first run.

To run the packaged JAR instead:

```bash
mvnw.cmd clean package     # or ./mvnw clean package
java -jar target/api-probe.jar
```

Swagger UI is available at <http://127.0.0.1:8080/swagger-ui.html>.

## Usage

1. Choose a method and enter a URL, for example
   `https://jsonplaceholder.typicode.com/posts/1`.
2. Add query parameters, headers, a body and authentication as needed.
3. Optionally select an environment to substitute `{{variables}}`.
4. Add assertions in the **Tests** tab, such as `STATUS_EQUALS 200` or
   `JSON_FIELD_EQUALS title = "..."`.
5. Press **Send** and inspect the status, time, size, body, headers and test
   results.
6. Executions appear in **History**; reusable requests can be saved into
   **Collections**.

Example request body for `POST /api/requests/execute`:

```json
{
  "method": "GET",
  "url": "https://api.example.com/users",
  "queryParams": [{"key": "page", "value": "1", "enabled": true}],
  "bodyType": "NONE",
  "auth": {"type": "BEARER", "token": "{{api_token}}"},
  "environmentId": 1,
  "runtimeVariables": {"api_token": "..."},
  "assertions": [
    {"type": "STATUS_EQUALS", "expected": 200},
    {"type": "RESPONSE_TIME_BELOW", "expected": 1000}
  ]
}
```

Network failures (timeout, refused connection, unknown host) return HTTP 200
with `responseReceived=false` and an `errorMessage`, so the UI can tell "the
API answered 404" apart from "we never reached the API". Validation errors
return 4xx with `{errorCode, message, timestamp}`.

### Example requests with FreeAPI

[FreeAPI.app](https://freeapi.app) is a free, open-source API hub with public
endpoints and no key or sign-up. The sidebar's **Load an example…** menu fills
the editor with one of 11 ready-made requests; nothing is sent until you press
**Send**. Examples include random quotes, jokes, meals, products, dog and cat
breeds, stocks, random users, and paginated users, books and YouTube videos.

The base URL is:

```text
https://prod-main-api-704464-00tre1p1erm.compute.instacloud-edge.com/api/v1
```

FreeAPI wraps every response in the same envelope (`statusCode`, `data`,
`message`, `success`), which makes it a useful demonstration of
`JSON_FIELD_EQUALS` with paths such as `data.page`. The hosted server resets
its database every two hours, and it is a third-party service, so do not send
real credentials to it.

## API endpoints

There are 18 REST endpoints, documented interactively in Swagger UI.

| Group | Endpoints |
|---|---|
| Execution | `POST /api/requests/execute` |
| History | `GET /api/history`, `GET /api/history/{id}`, `DELETE /api/history/{id}`, `DELETE /api/history` |
| Collections | `GET/POST /api/collections`, `PUT/DELETE /api/collections/{id}` |
| Saved requests | `GET/POST /api/collections/{id}/requests`, `GET/PUT/DELETE /api/saved-requests/{id}` |
| Environments | `GET/POST /api/environments`, `PUT/DELETE /api/environments/{id}` |

## Testing

```bash
mvnw.cmd test        # Windows
./mvnw test          # Linux / macOS
```

The project has **64 automated tests, all passing** (0 failures, 0 skipped).
They cover URL building, variable resolution, authentication, redaction and
assertions, plus repository integration tests against a temporary SQLite file,
HTTP execution tests against a local `HttpServer` mock, and MockMvc controller
tests including the Host/Origin guard. No test needs internet access.

## Measured performance

The numbers below come from `benchmarks/results.json`, produced by
`python benchmarks/benchmark.py` against the packaged JAR and a local mock
target. They are measurements from one development machine, not production
guarantees.

| Metric | Measured |
|---|---|
| Sequential 1,000 requests | avg 15.23 ms, P95 31.66 ms, 100% success |
| 20 concurrent workers, 1,000 requests | avg 152.15 ms, P95 327.93 ms, 129.7 req/s |
| History page (20 of 10,000 records) | avg 12.75 ms, P95 30.75 ms |
| Direct target baseline (no API Probe) | avg 3.77 ms |

Benchmark environment: Windows 11, Intel 8-core CPU, 7.8 GB RAM, Java
21.0.12.1 LTS and Python 3.13.6, with API Probe on `127.0.0.1:8181` and the
mock target on `127.0.0.1:9199`. History persistence was enabled, so each
measured request includes a SQLite insert. Methodology, interpretation and
limitations are documented in
[docs/benchmark-results.md](docs/benchmark-results.md).

### Public API validation

A separate run sent 61 requests through API Probe to HTTPBin, JSONPlaceholder
and DummyJSON on 9 December 2026. It covered all 7 methods, headers, query
parameters, JSON bodies, basic/bearer/API-key authentication, five assertion
types and expected 3xx/4xx/5xx responses.

| Metric | Result |
|---|---|
| Responses received | 61 / 61 (0 transport errors) |
| Expected status matched | 61 / 61 |
| Assertions passed | 138 / 138 |
| Average latency | 291 ms |
| P95 latency | 357 ms |

This is a correctness and coverage check against third-party services, not a
load test. Its latency is dominated by public-internet and provider response
times. Methodology, per-provider results and limitations:
[docs/public-api-validation.md](docs/public-api-validation.md).

## Security notes

API Probe intentionally fetches user-supplied URLs, so it is shaped like an
SSRF tool and is safe only as a local single-user application.

- It binds to `127.0.0.1`; a filter rejects non-loopback `Host` headers and
  foreign `Origin` headers.
- Only http and https are allowed. URL-embedded credentials are rejected,
  redirects are not followed, and TLS verification stays enabled.
- Response size and timeouts are capped, and the typed request body is
  limited to 1 MB.
- No CORS headers are sent, and responses are rendered as plain text.
- Secrets are not persisted or logged: saved requests strip auth secrets,
  secret environment variables store an empty value, and history is redacted
  for `Authorization`/`Cookie` headers and known secret values.

**Do not expose the execution endpoint to the public internet.** A public
deployment would need authentication, egress allowlisting and destination
validation.

## Limitations

- Single user and single machine. SQLite's one-writer model limits heavy
  concurrency, although the benchmark completed 1,000 requests at 20 workers
  with no failures.
- No scripting, collection runners, scheduled tests, GraphQL, gRPC or
  WebSocket support.
- JSON-field assertions follow simple `a.b.c` object paths (no arrays or
  wildcards), and body assertions are substring checks.
- Payload storage in history is opt-in and redacted best-effort. URLs and
  headers are still recorded.

## What I learned

Building this project gave me hands-on experience with layered Spring Boot
design and constructor injection, the Java `HttpClient` API (streaming,
timeouts and failure handling), JDBC with `JdbcTemplate` and prepared
statements, Jackson for JSON processing, Jakarta Validation and a consistent
error contract. I also worked through SQLite pragmas such as WAL and foreign
keys, URL encoding, variable substitution, and practical security concerns
including SSRF containment, secret redaction and Host/Origin validation. On
the testing side, I wrote unit, repository, HTTP-execution and MockMvc tests,
and built a small Python benchmark harness to measure the application instead
of guessing.

## Documentation

- [docs/architecture.md](docs/architecture.md) — layers, request flow and package map.
- [docs/database.md](docs/database.md) — schema, indexes, JSON columns and pragmas.
- [docs/learning-guide.md](docs/learning-guide.md) — a guided walk through one GET and one POST.
- [docs/interview-guide.md](docs/interview-guide.md) — questions and answers about the design.
- [docs/benchmark-results.md](docs/benchmark-results.md) — local benchmark methodology and full results.
- [docs/public-api-validation.md](docs/public-api-validation.md) — public API coverage, results and limitations.
- [benchmarks/README.md](benchmarks/README.md) — how to run the benchmark and validation scripts.
