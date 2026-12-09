# Architecture

API Probe is a single-user, local-first REST API testing tool. The
browser never calls target APIs directly — every execution goes through
the backend, which is what makes authentication, assertions, history
and size/time limits enforceable in one place.

## High-level diagram

```text
+---------------------------------------------------------------+
|  Browser (single page app, vanilla JS)                        |
|  index.html + css/styles.css + js/*.js (6 modules)            |
|  - request builder (method, URL, params, headers, body, auth) |
|  - response viewer (pretty/raw, copy, download)               |
|  - history / collections / environments panels                |
+---------------------------------------------------------------+
                 |  fetch()  JSON over HTTP
                 |  (loopback only: 127.0.0.1:8080)
+---------------------------------------------------------------+
|  Spring Boot backend                                          |
|                                                               |
|  LocalhostGuardFilter  (Host/Origin validation, §20)          |
|        |                                                      |
|  Controllers  (/api/requests, /api/history, /api/collections, |
|        |       /api/saved-requests, /api/environments)         |
|  Services     (HttpExecutionService orchestrates execution)   |
|        |                                                      |
|  Repositories (JdbcTemplate, parameterized SQL only)          |
|        |                                                      |
|  SQLite       (data/apiprobe.db, WAL, foreign_keys=ON)        |
|                                                               |
|  HttpExecutionService also owns an HttpClient that calls ---> +---- target API
+---------------------------------------------------------------+
```

## Layered architecture (controller → service → repository)

The backend follows the classic three-layer pattern. Each layer has one
job, which keeps classes small and testable:

| Layer | Packages | Responsibility |
|---|---|---|
| Controller | `com.apiprobe.controller` | HTTP only: paths, status codes, `@Valid` DTOs. No SQL, no business rules. |
| Service | `com.apiprobe.service` | Business logic: execution workflow, assertion engine, secret stripping, pagination rules. |
| Repository | `com.apiprobe.repository` | SQL only: parameterized `JdbcTemplate` queries, row mapping. No business logic. |
| Model | `com.apiprobe.model` | Immutable Java records mirroring table rows. |
| DTO | `com.apiprobe.dto` | Mutable POJOs crossing the HTTP boundary (Jackson-friendly). |
| Util | `com.apiprobe.util` | Pure static helpers: URL building, variable resolution, auth construction, redaction. |
| Config | `com.apiprobe.config` | Beans: shared `HttpClient`, `RequestLimits`, SQLite pragmas. |
| Exception | `com.apiprobe.exception` | `AppException` + `ErrorCode` enum; `GlobalExceptionHandler` maps everything to one error contract. |
| Security | `com.apiprobe.security` | `LocalhostGuardFilter` (Host/Origin checks). |

Dependencies point inward: controllers depend on services, services on
repositories and utils. Spring constructs everything via constructor
injection (IoC container), so no class creates its own collaborators —
that is what makes the services unit-testable without a container
(e.g. `AssertionServiceTest` uses `new AssertionService(new ObjectMapper())`).

## Frontend–backend communication

```text
Browser form --(JSON)--> POST /api/requests/execute
                             |
                             v
                    HttpExecutionService.execute()
                             |
                             +----> java.net.http.HttpClient ----> target API
                             |
              <-- JSON (ExecuteResponseDto) -----
```

- The frontend sends the *complete* request configuration (method, URL,
  query params, headers, body, auth, environment id, runtime secret
  values, assertions, timeout, storePayloads flag) as one JSON body.
- The backend returns one JSON body describing what happened: status,
  measured time/size, headers, body (UTF-8 text or base64 for binary),
  per-assertion results, and the history id.
- **Network failures are data, not errors:** if the target cannot be
  reached, the response is still HTTP 200 with
  `responseReceived=false` + `errorMessage`. Only *validation* problems
  (bad URL scheme, malformed JSON body, auth conflict…) become HTTP 4xx
  via `GlobalExceptionHandler`.
- All other endpoints are plain CRUD over SQLite (see `docs/database.md`).

## Request execution flow

`HttpExecutionService.execute()` is the heart of the application:

```text
1. Environment variables
   EnvironmentService.buildVariableMap() merges stored non-secret values
   with runtime secret values (memory only). {{placeholders}} are
   substituted in URL, headers, params, body, form fields and auth.

2. Validation (fail fast, before anything is sent)
   HeaderValidator (tokens, no CR/LF injection, restricted headers)
   AssertionService.validate()      (structural checks per assertion type)
   checkAuthenticationConflicts()   (manual header vs. auth method)
   buildFinalUrl()                  (http/https only, absolute, host present,
                                     no embedded credentials)

3. Body building (per BodyType)
   JSON  -> parsed by Jackson (syntax check), sent as application/json
   TEXT  -> UTF-8 bytes, text/plain;charset=UTF-8
   FORM  -> key/value rows URL-encoded, application/x-www-form-urlencoded
   NONE  -> no body. GET/HEAD never carry a body even if one is typed.

4. Authentication (AuthenticationBuilder)
   BEARER  -> Authorization: Bearer <token>
   BASIC   -> Authorization: Basic base64(user:password)
   API_KEY -> header or query parameter, per ApiKeyLocation

5. Timed execution
   HttpRequest built with clamped timeout (default 10 s, max 30 s).
   Redirects are NEVER followed (the user sees the real 3xx).
   Elapsed time measured with System.nanoTime() over headers + body.
   Body read in 8 KB chunks; reading stops at the 5 MB cap
   (RESPONSE_TOO_LARGE) instead of buffering an unbounded response.

6. Assertions
   AssertionService.evaluate() runs every assertion independently —
   one failure never stops the others.

7. Sanitized history (best effort)
   Request/response stored redacted (SensitiveDataRedactor strips
   Authorization/Cookie values and known secret strings). Payloads are
   only stored when storePayloads=true. A DB failure here sets
   `historyWarning` on the response instead of discarding it.

8. Response DTO returned to the browser.
```

Failure mapping during step 5:

| Failure | Result |
|---|---|
| Timeout (`HttpTimeoutException`) | `responseReceived=false`, "Request timed out after N ms." |
| Unknown host | `responseReceived=false`, "Unknown host…" |
| Connection refused | `responseReceived=false`, "Connection refused by the target server." |
| SSL/TLS error | `responseReceived=false`, "SSL/TLS certificate error…" |
| Body over 5 MB | `responseReceived=false`, "Response body exceeds the limit…" |

Every attempt — success or failure — is written to `request_history`.

## Responsibilities of important classes

| Class | Why it exists | Key methods |
|---|---|---|
| `HttpExecutionService` | Orchestrates one execution end-to-end (steps above). | `execute()` |
| `AssertionService` | Validates and evaluates the 5 assertion types against a received response. | `validate()`, `evaluate()` |
| `EnvironmentService` | CRUD + variable-map building; strips secrets before persistence. | `buildVariableMap()` |
| `HistoryService` | Save/search/detail logic; whitelisted sorts; JSON column parsing. | `search()`, `findById()` |
| `CollectionService` / `SavedRequestService` | Collection CRUD; saved requests with secrets stripped on save. | `create()`, `withoutSecrets()` |
| `HistoryRepository` | All `request_history` SQL; sort whitelist; LIKE escaping. | `insert()`, `search()`, `count()` |
| `UrlBuilder` | Query-string assembly with percent-encoding (fragment-aware). | `appendQueryParams()`, `encode()` |
| `VariableResolver` | `{{name}}` substitution with precise missing/secret errors. | `resolve()`, `resolveInPlace()` |
| `AuthenticationBuilder` | Builds AuthValues (header or query) + collects secret strings for redaction. | `build()`, `secretValues()` |
| `SensitiveDataRedactor` | Removes secrets before persistence (known header names + known secret values). | `redactSecrets()`, `redactHeaderRows()` |
| `HeaderValidator` | RFC 7230 token checks, CR/LF injection defence, restricted-header list. | `validateAll()` |
| `GlobalExceptionHandler` | One `@RestControllerAdvice`: every error becomes `{errorCode, message, timestamp}`. | handlers per exception type |
| `LocalhostGuardFilter` | Rejects non-loopback Host headers and foreign Origins (DNS-rebinding / CSRF-shape defence). | `doFilterInternal()` |
| `AppConfig` | Shared `HttpClient` bean (redirects NEVER, 10 s connect timeout) + `RequestLimits` binding. | `httpClient()` |
| `DatabaseConfig` | WAL mode + busy_timeout pragmas at startup. | `databaseInitializer()` |

## Security shape (summary)

Full detail lives in the README's security section and §20 of the spec.
In short: bind to 127.0.0.1, validate Host/Origin, http/https only, no
embedded URL credentials, no redirect following, TLS verification stays
on, streamed 5 MB response cap, clamped timeouts, parameterized SQL
everywhere, secrets never persisted or logged, responses rendered as
plain text in the browser (no XSS from target APIs).

## Package map

```text
com.apiprobe
|-- ApiProbeApplication        entry point; creates DB dir before context starts
|-- config/                    AppConfig, DatabaseConfig, RequestLimits
|-- controller/                Request, History, Collection, SavedRequest, Environment
|-- service/                   HttpExecution, Assertion, History, Environment,
|                              Collection, SavedRequest
|-- repository/                History, Collection, SavedRequest, Environment
|-- model/                     records: HistoryEntry, RequestCollection,
|                              SavedRequest, Environment + enums
|-- dto/                       HTTP-boundary POJOs (requests/responses/errors)
|-- util/                      UrlBuilder, VariableResolver, AuthenticationBuilder,
|                              SensitiveDataRedactor, HeaderValidator, HttpStatusText
|-- exception/                 AppException, ErrorCode, NotFoundException,
|                              GlobalExceptionHandler
+-- security/                  LocalhostGuardFilter
```
