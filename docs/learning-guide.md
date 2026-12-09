# Learning guide

A beginner-friendly walkthrough of the API Probe codebase. Every concept
below is explained **as it is used in this project**, with real snippets.
Read it in order the first time; afterwards use it as a reference.

Companion docs: [architecture.md](architecture.md) (the shape),
[database.md](database.md) (the storage), [interview-guide.md](interview-guide.md)
(Q&A for interviews).

---

## 1. The one idea to hold onto

API Probe is three layers deep:

```text
browser  →  controller  →  service  →  repository  →  SQLite
                                │
                                └──→  java.net.http.HttpClient  →  target API
```

- **Controllers** translate HTTP ↔ Java objects and nothing else.
- **Services** contain the rules ("what must happen").
- **Repositories** contain SQL and nothing else.
- **Utils** are pure functions (string in → string out) with no Spring.

If you understand that split, the whole project is just reading files
top-down.

## 2. One complete GET request, end to end

You type `GET http://127.0.0.1:9099/users`, add query params
`page=1`, `limit=10`, and click **Send**.

### Step 1 — the browser builds JSON

`js/api.js` collects the form state into an `ExecuteRequestDto`-shaped
object and sends it with `fetch()`:

```js
const body = {
  method: "GET",
  url: "http://127.0.0.1:9099/users",
  headers: [],
  queryParams: [ {key:"page", value:"1", enabled:true}, ... ],
  bodyType: "NONE",
  auth: { type: "NONE" },
  environmentId: null,
  runtimeVariables: {},
  timeoutMs: 10000,
  storePayloads: false,
  assertions: []
};
fetch("/api/requests/execute", { method: "POST", headers: {"Content-Type":"application/json"}, body: JSON.stringify(body) });
```

Why does the browser not call the target API directly? Two reasons you
will meet again below: **CORS** (browsers block cross-origin reads) and
the fact that we want the *backend* to own execution, timing, history
and redaction.

### Step 2 — Spring parses and validates

Jackson turns the JSON into `ExecuteRequestDto` (a POJO with getters/
setters — Jackson needs setters to fill it). `@Valid` triggers Jakarta
Validation: `@NotBlank` on `url`, `@NotNull` on `method`/`bodyType`.
A failure never reaches our code — `GlobalExceptionHandler` turns
`MethodArgumentNotValidException` into a 400 with the standard error body.

### Step 3 — the controller is a pass-through

```java
@PostMapping("/execute")
public ExecuteResponseDto execute(@Valid @RequestBody ExecuteRequestDto request) {
    return httpExecutionService.execute(request);
}
```

That is the entire controller logic. Controllers that contain business
rules become untestable spaghetti; here the interesting work is in the
service.

### Step 4 — the service prepares, validates, builds

`HttpExecutionService.execute()` runs the 10-step workflow documented in
[architecture.md](architecture.md). For this GET:

1. **Variables** — `environmentService.buildVariableMap(null, …)` returns
   an empty map, so `resolveVariables()` returns immediately (no
   substitution without a selected environment).
2. **Validation** — headers (none), assertions (none), auth conflicts
   (auth type is NONE → skipped).
3. **URL** — `buildFinalUrl()` checks scheme/host/credentials with
   `java.net.URI`, then `UrlBuilder.appendQueryParams()` appends the
   enabled params:

```java
// UrlBuilder.appendQueryParams - the core loop
for (KeyValueDto param : params) {
    if (param == null || !param.isEnabled() || param.getKey() == null || param.getKey().isBlank()) {
        continue; // disabled or empty rows are ignored
    }
    if (!result.isEmpty() && !endsWithSeparator(result)) {
        result.append(result.indexOf("?") >= 0 ? '&' : '?');
    }
    result.append(encode(param.getKey()))
          .append('=')
          .append(encode(param.getValue() == null ? "" : param.getValue()));
}
```

`encode()` is `URLEncoder.encode(value, "UTF-8")`: space → `+`,
`&` → `%26`. Result: `http://127.0.0.1:9099/users?page=1&limit=10`.

4. **Body** — `bodyType == NONE` → `null`. GET never carries a body.

### Step 5 — the actual HTTP call, timed

```java
long startedAt = System.nanoTime();
HttpResponse<InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
statusCode = response.statusCode();
responseHeaders = new LinkedHashMap<>(response.headers().map());
responseBodyBytes = readBodyWithLimit(response.body());
responseTimeMs = elapsedMillis(startedAt);
```

Three deliberate choices here:

- `System.nanoTime()` (not `currentTimeMillis()`) — monotonic clock,
  nanosecond precision, immune to system-clock adjustments.
  `(System.nanoTime() - startedAt) / 1_000_000` converts to ms.
- `BodyHandlers.ofInputStream()` — we get a *stream*, so we can cap
  reading at 5 MB while bytes arrive instead of buffering an unbounded
  response first:

```java
while ((read = in.read(chunk)) != -1) {
    total += read;
    if (total > limits.maxResponseBytes()) {
        throw new AppException(ErrorCode.RESPONSE_TOO_LARGE, ...);
    }
    buffer.write(chunk, 0, read);
}
```

- The shared `HttpClient` bean is configured with
  `.followRedirects(HttpClient.Redirect.NEVER)` — a 302 must reach the
  user as a real 302, not be silently followed.

### Step 6 — assertions and response DTO

`bodyText` is decoded (UTF-8 for text-like content types, `null` for
binary — binary goes back as base64 in `dto.body` with
`bodyEncoding="base64"`). `AssertionService.evaluate()` runs each
assertion independently. The service fills `ExecuteResponseDto`:
`responseReceived=true`, status, `HttpStatusText.of(200)` → `"OK"`,
measured time, byte count.

### Step 7 — history: service → repository → SQLite

`saveHistory()` builds a `HistoryEntry` record with redacted JSON
columns and calls `historyService.save(entry)`, which is one line:

```java
// HistoryService
public long save(HistoryEntry entry) {
    return historyRepository.insert(entry);
}
```

The repository binds 14 `?` parameters and reads back the generated id
with `GeneratedKeyHolder`. One INSERT statement, one transaction —
that's the whole "repository" concept.

### Step 8 — back to the browser

Spring serializes `ExecuteResponseDto` to JSON. The frontend renders
status pill, time, size, pretty-printed JSON body and (empty) test
results. If you now open the History tab, your GET is the newest row —
it was written before the response left the server.

**Failure variant:** if the target is down, `send()` throws
`ConnectException`, the catch block builds a
`responseReceived=false` DTO with `errorMessage="Connection refused…"`,
saves history (with `response_status` NULL), and returns HTTP 200.
The UI can therefore show "we never reached it" distinctly from
"the API answered 404". This is a deliberate API design decision, not
an accident.

## 3. One complete POST request, end to end

You pick `POST`, type `{"city":"Berlin"}` as a JSON body, add a
`BEARER` token `abc123` and a `STATUS_EQUALS 200` assertion.

Differences from the GET walkthrough, in the order they happen:

1. **Browser JSON** carries `"bodyType":"JSON"`, `"body":"{\"city\":\"Berlin\""}`,
   `"auth":{"type":"BEARER","token":"abc123"}` and the assertion.
2. **Body building** (`buildBody`): Jackson parses the body
   (`objectMapper.readTree(text)`) purely as a syntax check — invalid
   JSON fails fast with `INVALID_JSON` *before* any network traffic.
   The original text is sent byte-for-byte as UTF-8 with
   `Content-Type: application/json` (unless the user set their own
   Content-Type header, which always wins).
3. **Auth** (`AuthenticationBuilder.build`): produces
   `Authorization: Bearer abc123` as an extra header row. The secret
   string `abc123` is also returned in `secretValues()` so it can be
   redacted from anything persisted.
4. **Request building**: POST allows a body, so the publisher is
   `BodyPublishers.ofByteArray(bytes)`. Method name comes from the enum:
   `builder.method(request.getMethod().name(), publisher)`.
5. **Timeout clamping**: `limits.clampTimeout(request.getTimeoutMs())`
   — null/≤0 → 10 s default; above 30 000 → 30 000.
6. **Assertions**: after the response, `STATUS_EQUALS` compares the
   received status with `number(assertion).intValue()`. The result
   object carries expected/actual/passed/message back to the UI:
   `"PASS - Status code equals 200"`.
7. **History**: the URL/headers/body columns are passed through
   `SensitiveDataRedactor` first — `Authorization` values become
   `"[REDACTED]"`, and the literal string `abc123` is scrubbed anywhere
   it appears (e.g. echoed into a URL). With `storePayloads=false`
   (default) the body columns are NULL.
8. **Response**: the mock echoes `{"city":"Berlin"}`; the frontend
   pretty-prints it and shows `Tests: 1/1 passed`.

## 4. Class-by-class reference

For each important class: why it exists, what it owns, who depends on
it, its key methods, the Java/Spring concepts it teaches, what breaks
without it, and how to extend it.

### `ApiProbeApplication` (entry point)

- **Why**: Spring needs a class annotated `@SpringBootApplication` to
  bootstrap. Also: the SQLite directory must exist *before* the context
  starts (Hikari opens the file during bean creation).
- **Owns**: `main()` + database-directory creation from `DB_PATH`.
- **Depends on**: nothing (framework calls it).
- **Key method**: `createDatabaseDirectory()` — resolves system property
  → env var → default `./data/apiprobe.db`, creates parent dirs.
- **Concepts**: annotations as configuration; `@SpringBootApplication`
  = `@Configuration` + `@EnableAutoConfiguration` + component scan.
- **If removed**: the app cannot start.
- **Extend**: add startup validation here (before context creation).

### `AppConfig` + `RequestLimits` (config)

- **Why**: one shared `HttpClient` (it owns a connection pool and
  threads — creating one per request would leak), and typed access to
  `app.request.*` properties.
- **Owns**: `httpClient()` bean (10 s connect timeout, redirects NEVER);
  `RequestLimits` record bound by `@ConfigurationProperties`.
- **Depends on**: `HttpExecutionService`.
- **Key methods**: `httpClient()`, `clampTimeout(requested)`.
- **Concepts**: `@Bean` factory methods become the IoC container's
  singletons; records as immutable configuration; relaxed binding
  (`max-response-bytes` → `maxResponseBytes`).
- **If removed**: every execution would build its own client, and limits
  would be scattered `@Value` fields.
- **Extend**: add a new limit property + field here; it appears in
  `application.properties` automatically.

### Controllers (`RequestController`, `HistoryController`, …)

- **Why**: translate HTTP to method calls. Status codes live here
  (201 on create, 204 on delete).
- **Owns**: URL paths, `@Valid`, query/path params.
- **Depends on**: their service.
- **Concepts**: `@RestController` (body = JSON via Jackson),
  `@RequestMapping` path composition, `@GetMapping`/`@PostMapping`/…,
  `ResponseEntity` for non-200 status control, OpenAPI annotations for
  Swagger.
- **If removed**: no HTTP surface at all.
- **Extend**: add an endpoint = one annotated method delegating to the
  service. Do not put logic here.

### `HttpExecutionService` (the core)

- **Why**: someone must own the 10-step execution workflow; putting it
  in a service keeps the controller a pass-through.
- **Owns**: variable resolution call, validation order, body building,
  auth application, timed send, streamed size cap, failure mapping,
  history persistence.
- **Depends on**: `HttpClient`, `RequestLimits`, `EnvironmentService`,
  `AssertionService`, `HistoryService`, `ObjectMapper`.
- **Key methods**: `execute()`, `buildFinalUrl()`, `buildBody()`,
  `readBodyWithLimit()`, `failedExecution()`, `saveHistory()`.
- **Concepts**: Java `HttpClient` (`HttpRequest` builder, `BodyPublishers`,
  `BodyHandlers.ofInputStream`), exception taxonomy (`HttpTimeoutException`,
  `UnknownHostException`, `ConnectException`, `SSLException`,
  `InterruptedException` — note the interrupt flag is restored),
  `System.nanoTime()` timing, switch expressions over enums.
- **Thread safety**: the service holds no mutable per-request state —
  everything lives in locals — so one instance safely serves concurrent
  Tomcat threads. (The bean is a singleton; statelessness is what makes
  that correct.)
- **If removed**: execution logic would leak into the controller and
  could not be tested without HTTP (see `HttpExecutionServiceTest`,
  which drives it against a local `HttpServer`).
- **Extend**: new body type → add a `BodyType` enum value + a case in
  `buildBody()`. New failure kind → catch block + message.

### `AssertionService`

- **Why**: assertion rules (validation + evaluation) are a self-contained
  domain; isolating them makes the five types easy to test one by one.
- **Owns**: structural validation (`validate`, called *before* sending)
  and evaluation (`evaluate`, called after) with per-assertion isolation.
- **Depends on**: `ObjectMapper` only — trivially unit-testable.
- **Key methods**: `validate()`, `evaluate()`, `evaluateOne()` (switch
  over `AssertionType`), `valuesMatch()` (type-aware JSON comparison:
  string `"42"` ≠ number `42`).
- **Concepts**: enum switch expressions, Jackson `JsonNode` tree model,
  `BigDecimal` comparison (`compareTo` — `equals` on BigDecimal is
  scale-sensitive, a classic trap), fail-fast vs. collect-all error styles.
- **If removed**: `HttpExecutionService` would grow a tangle of
  conditionals and the five types could not be tested in isolation.
- **Extend**: new assertion = enum value + validation case + evaluation
  case. Nothing else changes.

### `EnvironmentService`

- **Why**: cycles of "store variables safely" (strip secrets) and
  "build the runtime map" (merge stored + runtime secrets) deserve one home.
- **Owns**: CRUD + `buildVariableMap()` + secret stripping on serialize.
- **Key methods**: `create()`, `update()`, `buildVariableMap()`.
- **Concepts**: defence-in-depth (strip at the service layer so no
  repository caller *can* persist a secret); `Map<String,String>` with
  `null` values used as "key exists, value missing" markers — which is
  why `VariableResolver` distinguishes "not defined" from "secret
  without a value".
- **If removed**: secrets could reach SQLite from any caller.
- **Extend**: variable expiry/source = new fields on
  `EnvironmentVariableDto` + merge rules here.

### `HistoryService` / `HistoryRepository`

- **Why**: search semantics (whitelist sorts, pagination maths, filter
  validation) are business rules; SQL is not. Two classes, two jobs.
- **Owns**: `search()` validates page/size/sort and computes
  `totalPages`; the repository builds parameterized SQL with
  `ORDER BY <whitelisted column> DESC, id DESC LIMIT ? OFFSET ?`.
- **Concepts**: generics (`PageResultDto<HistorySummaryDto>` reused by
  every list endpoint), whitelist-against-injection for identifiers that
  cannot be bound as parameters, LIKE escaping, defensive JSON parsing.
- **If removed**: SQL string building would be scattered across callers.
- **Extend**: new filter = one condition in `appendWhere` + one service
  parameter.

### `CollectionService` / `SavedRequestService` + repositories

- **Why**: collections own saved requests (1-N); saved-request rules
  (strip auth secrets, store FORM bodies as rows) live in the service.
- **Concepts**: foreign keys + cascade deletes; serializing DTO graphs to
  JSON columns; `withoutSecrets()` keeps only `{{placeholders}}` in
  saved auth.
- **Extend**: nested folders would mean a `parent_id` FK + recursive DTO.

### Utils (`UrlBuilder`, `VariableResolver`, `AuthenticationBuilder`, …)

- **Why**: pure static functions — the easiest code to unit test
  (22 of the 64 tests need no Spring at all).
- **Concepts**:
  - `UrlBuilder`: URL anatomy (fragment must stay last), `URLEncoder`
    form-encoding rules, `StringBuilder` append patterns.
  - `VariableResolver`: regex `Pattern`/`Matcher`, `quoteReplacement`
    (a `$` in a value would otherwise be read as a group reference).
  - `AuthenticationBuilder`: `Base64` encoding for Basic auth; returning
    "values to send" + "secrets to redact" as one record.
  - `HeaderValidator`: RFC 7230 token regex; CR/LF header-injection
    defence; HttpClient's restricted-header list.
  - `SensitiveDataRedactor`: two-layer redaction (known header *names*
    always; known secret *values* wherever they appear, ≥4 chars).
- **If removed**: the service would inline string surgery and lose the
  fast unit tests.
- **Extend**: new util = static methods + a `*Test` class; no wiring needed.

### `GlobalExceptionHandler` + `AppException`/`ErrorCode`

- **Why**: one error contract (`{errorCode, message, timestamp}`)
  everywhere, no stack traces or SQL leaking to the browser.
- **Concepts**: `@RestControllerAdvice` (cross-cutting exception mapping),
  a single exception type + enum code instead of a class hierarchy
  (fewer files, same information), mapping rules (validation → 400,
  not-found → 404, method-not-allowed → 405, DB/unexpected → 500).
- **Extend**: new error kind = enum value + (optionally) a handler branch.

### `LocalhostGuardFilter`

- **Why**: host/origin checks must run *before* the DispatcherServlet;
  filters are the right tool (servlet-filter chain).
- **Depends on**: nothing — it rejects with the same JSON contract written
  manually.
- **Concepts**: `OncePerRequestFilter`, `FilterChain`, DNS-rebinding
  (Host header is the only signal), why CORS preflight is *not* our
  problem (we never send `Access-Control-Allow-*`, and non-local Origins
  are rejected outright).
- **If removed**: any web page the user visits could probe the local app.
- **Extend**: allow-list extra origins for a deliberate remote demo —
  with authentication, never origin-check alone (see §20).

### Frontend (`static/js/*.js`)

- **Why**: no framework — the spec asks for vanilla JS, and six small
  modules (`app`, `api`, `history`, `collections`, `environments`,
  `assertions`) map 1:1 to UI areas.
- **Concepts**: `fetch` promises, rendering via `textContent` (never
  `innerHTML` with API data — that is the XSS defence for step "render
  external responses as plain text"), a single `AppState` object shared
  across modules.
- **Extend**: new panel = new module + one `<section>` in `index.html`.

## 5. Concept map (spec §25 checklist)

| Concept | Where to see it in API Probe |
|---|---|
| OOP / encapsulation | Services hide collaborators behind constructors; DTO fields are private with getters/setters; utils are `final` with private constructors. |
| Constructors | Constructor injection everywhere; compact constructors on records. |
| Enums | `HttpMethod`, `BodyType`, `AuthType`, `AssertionType`, `ApiKeyLocation`, `ErrorCode` — exhaustiveness is compiler-checked in switches. |
| Collections | `List<KeyValueDto>` rows, `Map<String,String>` variables, `Map<String,List<String>>` headers. |
| Generics | `PageResultDto<T>`, `parseList(json, TypeReference<T>)`. |
| Exception handling | `AppException` + `GlobalExceptionHandler`; network failures as *data* (`responseReceived=false`). |
| Dependency injection / IoC | Spring builds every bean; services receive collaborators via constructors. |
| Java HttpClient | `AppConfig.httpClient()` bean; `HttpExecutionService` send/receive path. |
| JDBC / JdbcTemplate | All repositories; `GeneratedKeyHolder` for ids. |
| Jackson | DTO (de)serialization, `JsonNode` tree in assertions, JSON columns. |
| DTOs | request/response/error POJOs in `dto/`; records for DB rows in `model/`. |
| REST / HTTP methods / status codes | 18 endpoints; 201/204 on writes; 400/403/404/405/500 error contract. |
| URL encoding | `UrlBuilder.encode()` (`URLEncoder`, UTF-8). |
| DB relationships | `saved_requests.collection_id` FK, `ON DELETE CASCADE`. |
| SQL injection prevention | `?` binding everywhere; sort whitelist; LIKE escaping. |
| CORS | No CORS headers are ever sent; the frontend is same-origin; foreign Origins are rejected by the filter. |
| SSRF | The app *is* an SSRF-shaped tool by design (it fetches user URLs) — contained by loopback binding + Host/Origin guard + scheme allowlist; never expose it publicly. See README security section. |
| Thread safety | Stateless singleton services; one shared thread-safe `HttpClient`; small Hikari pool (5) bounding SQLite writers. |
| Testing | Pure unit tests (utils, assertions), `@SpringBootTest` integration tests on a temp SQLite file, `HttpServer`-backed execution tests, MockMvc controller tests — 64 tests, all local. |

## 6. How to study this codebase

1. Read `docs/architecture.md` for the shape.
2. Follow §2 above with the debugger or `log` statements: set a
   breakpoint in `HttpExecutionService.execute()` and watch each step.
3. Read `AssertionService` — it is the best first "real logic" file.
4. Read `HistoryRepository` — the best first SQL file.
5. Run the tests class by class (`mvnw -Dtest=UrlBuilderTest test`) and
   read each test as a specification.
6. Try one extension per layer: a new util (utils), a new assertion
   type (service), a new filter field (controller→service→repository).
