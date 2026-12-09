# Public API validation

This report is a **correctness and coverage validation** of API Probe against
three free public APIs. It is separate from the local benchmark in
[benchmark-results.md](benchmark-results.md): that benchmark measures API
Probe against a controlled local mock server, while this run checks how the
application behaves with real third-party endpoints over the public internet.

The run is intentionally small and sequential. It is not a stress test and
does not claim production performance.

## Test date and environment

| Item | Value |
|---|---|
| Test date | 9 December 2026, 08:17 UTC |
| Operating system | Windows 11 (build 26300) |
| CPU | Intel64 family, 8 logical cores |
| RAM | 7.8 GB |
| Java | 21.0.12.1 LTS |
| Python (driver) | 3.13.6 |
| API Probe | Packaged JAR, `127.0.0.1:8182` |
| API Probe database | `data/public-validation.db` (separate from personal DB) |
| Concurrency | 1 request at a time |
| Delay between requests | 0.5 s |
| Per-request timeout | 15 s inside API Probe; 30 s client timeout |
| Warm-up | 5 unmeasured requests |
| Retry policy | Up to 2 retries, only for transient transport errors |

## API providers

| Provider | Base URL | Requests | What it covers |
|---|---|---:|---|
| HTTPBin | `https://httpbin.org` | 25 | Echoed headers/args, JSON bodies, all methods, auth, expected 3xx/4xx/5xx, redirects and delays |
| JSONPlaceholder | `https://jsonplaceholder.typicode.com` | 15 | REST resources, query filters, create/update/delete, 404s |
| DummyJSON | `https://dummyjson.com` | 21 | Products, users, posts, comments, todos, recipes, pagination, login and bearer auth |

All three are public demo APIs. DummyJSON's publicly documented demo account
is used only to exercise login and bearer authentication; no real credentials
are involved.

## Scope

The suite sends **61 measured requests** with **138 assertions**:

- All 7 supported methods: GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS.
- Request headers, repeated query parameters and JSON request bodies.
- JSON responses, JSON field assertions with dotted paths, body substring
  checks and response-header checks.
- Basic authentication (success and wrong password), bearer authentication
  (success and missing token), an API key in the query string, and DummyJSON
  login followed by an authenticated `/auth/me` call.
- Expected 3xx/4xx/5xx responses: 302, 400, 401 (four cases), 404 (four
  cases), 418 and 500.

Expected error statuses are counted as **expected outcomes**, not as failures.
Only a missing response (`responseReceived=false`) is treated as a transport
error.

## Methodology

The reproducible driver is
[`benchmarks/public_api_validation.py`](../benchmarks/public_api_validation.py).
It starts the packaged JAR on a dedicated database, waits for readiness, runs
five unmeasured warm-up requests, then sends the fixed suite in order with a
0.5 s pause between requests. Retries are limited to transient transport
failures (timeouts, connection resets or refused connections); an HTTP 4xx or
5xx response is never retried.

Definitions used below:

- **Execution success** - a real HTTP response was received from the target
  API, regardless of status code.
- **Expected-status match** - the received status equals the status the test
  expected.
- **Request pass** - the expected status matched and every assertion passed.
- **Assertion pass rate** - passed assertions divided by all assertions.
- **Latency** - `responseTimeMs` reported by API Probe for the outgoing HTTP
  call and body read. Client round-trip time (browser-equivalent path through
  the backend) is recorded separately in the JSON results.

Payload storage is disabled, so request and response bodies are not written to
the validation database.

## Results

### Overall

| Metric | Result |
|---|---:|
| Requests sent | 61 |
| Responses received | 61 |
| Transport errors | 0 |
| Execution success rate | 100.00% |
| Expected-status match | 61 / 61 (100.00%) |
| Requests passing all assertions | 61 / 61 (100.00%) |
| Assertions passed | 138 / 138 (100.00%) |
| Average latency | 291.02 ms |
| P95 latency | 357.00 ms |
| Minimum latency | 186.00 ms |
| Maximum latency | 1230.00 ms |
| Client round-trip average | 318.06 ms |
| Client round-trip P95 | 377.13 ms |

The maximum latency is the intentional HTTPBin `/delay/1` request, which makes
the target wait about one second before answering.

### Status distribution

| Status | Count | Class | Treatment |
|---:|---:|---|---|
| 200 | 47 | 2xx | Expected success |
| 201 | 2 | 2xx | Expected create response |
| 302 | 1 | 3xx | Expected redirect, not followed |
| 400 | 1 | 4xx | Expected client error |
| 401 | 4 | 4xx | Expected authentication failures |
| 404 | 4 | 4xx | Expected missing resources |
| 418 | 1 | 4xx | Expected teapot response |
| 500 | 1 | 5xx | Expected server error |

Totals: 49 responses in the 2xx class, 1 in 3xx, 10 in 4xx and 1 in 5xx.
There were no transport failures, so the status distribution covers all 61
requests.

### Provider breakdown

| Provider | Requests | Responses | Requests passed | Assertions | Avg latency | P95 latency |
|---|---:|---:|---:|---:|---:|---:|
| HTTPBin | 25 | 25 | 25 | 51 / 51 | 278.76 ms | 309.00 ms |
| JSONPlaceholder | 15 | 15 | 15 | 34 / 34 | 284.53 ms | 474.00 ms |
| DummyJSON | 21 | 21 | 21 | 53 / 53 | 310.24 ms | 357.00 ms |

### Method coverage

| Method | Requests | Requests passed | Assertions passed |
|---|---:|---:|---:|
| GET | 44 | 44 | 103 / 103 |
| POST | 4 | 4 | 13 / 13 |
| PUT | 3 | 3 | 6 / 6 |
| PATCH | 3 | 3 | 6 / 6 |
| DELETE | 3 | 3 | 6 / 6 |
| HEAD | 3 | 3 | 3 / 3 |
| OPTIONS | 1 | 1 | 1 / 1 |

### Assertion results

| Assertion type | Passed | Total |
|---|---:|---:|
| `STATUS_EQUALS` | 61 | 61 |
| `JSON_FIELD_EQUALS` | 52 | 52 |
| `BODY_CONTAINS` | 15 | 15 |
| `HEADER_EXISTS` | 9 | 9 |
| `RESPONSE_TIME_BELOW` | 1 | 1 |

The single response-time assertion is the 10,000 ms threshold on the
intentional `/delay/1` request.

### Expected non-2xx responses

| Test | Expected | Actual | Matched |
|---|---:|---:|---|
| HTTPBin `/status/400` | 400 | 400 | yes |
| HTTPBin `/status/401` | 401 | 401 | yes |
| HTTPBin `/status/404` | 404 | 404 | yes |
| HTTPBin `/status/418` | 418 | 418 | yes |
| HTTPBin `/status/500` | 500 | 500 | yes |
| HTTPBin wrong Basic password | 401 | 401 | yes |
| HTTPBin bearer without token | 401 | 401 | yes |
| HTTPBin `/redirect/1` | 302 | 302 | yes |
| JSONPlaceholder missing post | 404 | 404 | yes |
| JSONPlaceholder unknown path | 404 | 404 | yes |
| DummyJSON missing product | 404 | 404 | yes |
| DummyJSON `/auth/me` without token | 401 | 401 | yes |

## Interpretation

In this run API Probe received a real response for every request, matched
every expected status and passed every assertion. That includes the expected
client and server errors, which were handled as normal responses rather than
network failures.

The latency numbers are dominated by internet round-trip time and the public
providers' own response times. They are not comparable to the local benchmark,
where the target runs on the same machine. The average of about 291 ms and P95
of about 357 ms should be read as "this is what the public endpoints returned
during this run", not as a performance guarantee.

## Limitations

- One run on one machine and one network path. Public API latency and
  availability vary by location, time and provider load.
- The suite is a validation sample, not a load test, fuzzing run or exhaustive
  schema test.
- Public demo data can change. Assertions were chosen to avoid volatile fields
  where possible, but a provider changing its demo dataset could break a test.
- Only expected status codes and the assertions listed above are checked;
  response schemas are not validated in full.
- API Probe history persistence was enabled, so each measured request includes
  one SQLite insert. Payload bodies were not stored.
- No real credentials or private data were sent. DummyJSON's public demo
  account is used only for the authentication flow.
- A zero transport-error result in this run does not guarantee that the
  providers will always be reachable.

## Reproducing the run

Build the JAR first (the script also builds it if missing):

```bash
mvnw.cmd -q -DskipTests package     # Windows
./mvnw -q -DskipTests package       # Linux / macOS
```

Then run the validation:

```bash
python benchmarks/public_api_validation.py
```

Useful options:

```text
--delay 0.5            seconds between requests
--warmup 5             unmeasured requests before the suite
--retries 2            retries for transient transport errors only
--request-timeout 30   client timeout for one API Probe call
--output PATH          where to write the JSON results
```

The script starts API Probe on `127.0.0.1:8182` with a dedicated database,
writes results to `benchmarks/public-api-results.json`, and stops the
application when finished. The personal database and the local benchmark
results are not modified.

The raw per-request results - status, latency, attempts, assertion outcomes and
error messages - are in
[`benchmarks/public-api-results.json`](../benchmarks/public-api-results.json).
The existing local benchmark numbers in
[`benchmarks/results.json`](../benchmarks/results.json) and
[benchmark-results.md](benchmark-results.md) are unchanged.
