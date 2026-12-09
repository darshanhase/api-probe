# Benchmark results

All numbers below were **measured** by running `benchmarks/benchmark.py`
against the packaged JAR on a development machine. Nothing was estimated
or copied from documentation. Raw output is stored in
`benchmarks/results.json`.

## Summary table

| Metric | Measured result |
|---|---|
| Supported HTTP methods | 7 (GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS) |
| Implemented REST endpoints | 18 |
| Benchmark request count | 1,000 per execution benchmark |
| Average request latency (sequential) | 15.23 ms |
| P95 request latency (sequential) | 31.66 ms |
| Execution success rate (sequential) | 100.0 % (1,000 / 1,000) |
| Average request latency (20 workers) | 152.15 ms |
| P95 request latency (20 workers) | 327.93 ms |
| Concurrent execution duration | 7,710.89 ms for 1,000 requests |
| Concurrent throughput | 129.7 requests/second |
| Sequential throughput | 65.2 requests/second |
| Concurrent workers | 20 |
| History records tested | 10,000 |
| History retrieval latency (avg) | 12.75 ms per page of 20 |
| History retrieval latency (P95) | 30.75 ms |
| Automated tests passed | 64 / 64 (0 failures, 0 errors, 0 skipped) |
| Baseline: direct target call (no API Probe) | avg 3.77 ms, P95 5.77 ms |
| Estimated API Probe overhead per request | ≈ 11.5 ms (sequential avg − baseline avg) |

## Environment

| Item | Value |
|---|---|
| OS | Windows 11 (build 26300) |
| CPU | Intel64 family, 8 logical cores |
| RAM | 7.8 GB |
| Java | 21.0.12.1 LTS |
| Python (benchmark driver) | 3.13.6 |
| API Probe port | 127.0.0.1:8181 |
| Mock target port | 127.0.0.1:9199 |
| Database | `data/benchmark.db` (separate from the personal-use database) |

## Methodology

The benchmark script (`benchmarks/benchmark.py`, Python standard library
only) performs three measurements:

1. **Sequential execution** — 1,000 GET requests are sent one at a time
   through `POST /api/requests/execute` to a local mock target server.
   Each request carries one `STATUS_EQUALS` assertion, so the full path
   (variable resolution, validation, HTTP call, assertion evaluation,
   SQLite history write) is included in the measurement.
2. **Concurrent execution** — the same 1,000 requests are distributed
   across a 20-worker `ThreadPoolExecutor`.
3. **History retrieval** — 10,000 synthetic history rows are inserted
   directly into the benchmark database, then 500 paginated queries
   (`GET /api/history?page=N&size=20`, pages spread deterministically
   across all 500 pages) are measured. This benchmark runs *before* the
   execution benchmarks so the table contains exactly the synthetic
   population.

**Warm-up:** 50 unmeasured execution requests, 20 unmeasured history
queries and 200 direct baseline calls precede the measurements, so JIT
compilation and connection-pool growth do not dominate the numbers.

**History persistence:** enabled. Every executed request writes one
`request_history` row (payload bodies are not stored, which is the
default). The overhead estimate therefore includes the cost of the
SQLite insert — it is a measure of API Probe's end-to-end cost, not just
the HTTP call.

**End-to-end vs. target wait:** the *baseline* measurement calls the mock
target directly, bypassing API Probe (avg 3.77 ms). Subtracting it from
the sequential average (15.23 ms) estimates API Probe's own per-request
overhead at ≈ 11.5 ms — mostly JSON parsing/serialisation, validation,
assertion evaluation and the history insert.

## Interpretation

- Sequential throughput (65.2 req/s) vs. concurrent throughput
  (129.7 req/s): 20 workers roughly double throughput, but per-request
  latency rises (avg 152 ms vs. 15 ms) because of contention on the mock
  server, the 5-connection Hikari pool and SQLite's single-writer lock.
  For a single-user local tool this is acceptable; the application is
  designed for one person clicking "Send", not for load generation.
- History pages of 20 rows over 10,000 records answer in ~13 ms on
  average — pagination keeps the working set small, and the
  `executed_at` index serves the default sort.

## Limitations

- Loopback only: all traffic stays on 127.0.0.1, so no real network
  latency, TLS handshake cost or internet variability is represented.
- The mock target is a Python `ThreadingHTTPServer`; its own
  responsiveness bounds what the concurrent benchmark can show. (An
  early run used the default listen backlog of 5 and produced
  connection-refused failures *at the mock*; the backlog was raised to
  128 and the run repeated — the numbers above are from the fixed run.)
- One machine, one run per benchmark: no repetition statistics or
  confidence intervals. Treat the figures as order-of-magnitude
  evidence, not precise guarantees.
- Latencies are client-observed wall-clock times (including Python
  thread scheduling), not server-side timings.

## Reproducing

```bash
# build the JAR once (or let the script build it)
mvnw.cmd -q -DskipTests package        # Windows
./mvnw -q -DskipTests package          # Linux/macOS

python benchmarks/benchmark.py         # full run
python benchmarks/benchmark.py --requests 200 --workers 5   # smaller run
```

The script writes fresh measurements to `benchmarks/results.json` and
uses `data/benchmark.db`, never the personal database.
