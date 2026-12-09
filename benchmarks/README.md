# Benchmarks

Python standard-library-only benchmark script for API Probe. No JMeter,
no Gatling, no extra dependencies.

## Run

```bash
# Windows
mvnw.cmd -q -DskipTests package
python benchmarks\benchmark.py

# Linux / macOS
./mvnw -q -DskipTests package
python3 benchmarks/benchmark.py
```

Options: `--requests N` (default 1000), `--workers N` (default 20),
`--history-records N` (default 10000), `--history-queries N`
(default 500), `--warmup N` (default 50), `--skip-build`.

## What it does

1. Starts a local mock target server (127.0.0.1:9199).
2. Starts the packaged JAR on 127.0.0.1:8181 with a dedicated database
   (`data/benchmark.db` — the personal-use database is never touched).
3. Inserts 10,000 synthetic history records; measures 500 paginated
   history queries (Benchmark 3).
4. Warms up (50 unmeasured executions), measures a direct-to-target
   baseline, then 1,000 sequential executions (Benchmark 1) and
   1,000 executions across 20 workers (Benchmark 2).
5. Writes measured results to `benchmarks/results.json` and stops
   everything it started.

See `../docs/benchmark-results.md` for the recorded numbers, methodology
and limitations.

## Public API validation

`public_api_validation.py` sends 61 requests through API Probe to HTTPBin,
JSONPlaceholder and DummyJSON. It is a sequential correctness and coverage run,
not a stress test, and it uses a dedicated database
(`data/public-validation.db`) so the personal database is not touched.

```bash
python benchmarks/public_api_validation.py
```

Results are written to `benchmarks/public-api-results.json`; the report is in
`../docs/public-api-validation.md`.
