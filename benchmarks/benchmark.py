#!/usr/bin/env python3
"""Benchmark script for API Probe.

Runs three benchmarks against the locally built API Probe JAR and an
in-process mock target server (stdlib only - no third-party packages):

  Benchmark 1  1,000 sequential request executions through API Probe
  Benchmark 2  the same volume of requests through a 20-worker thread pool
  Benchmark 3  paginated history retrieval over 10,000 synthetic records

Everything binds to 127.0.0.1 and uses a dedicated database
(data/benchmark.db), so the personal-use database is never touched.

Usage:
    python benchmarks/benchmark.py                # full run (builds JAR if missing)
    python benchmarks/benchmark.py --requests 500 # smaller run
    python benchmarks/benchmark.py --help

Results are printed and stored in benchmarks/results.json.
docs/benchmark-results.md documents the measured numbers.
"""
from __future__ import annotations

import argparse
import datetime as _dt
import json
import math
import os
import platform
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

# ---------------------------------------------------------------
# Layout and ports (all loopback-only)
# ---------------------------------------------------------------
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAR = os.path.join(ROOT, "target", "api-probe.jar")
SCHEMA = os.path.join(ROOT, "src", "main", "resources", "schema.sql")
BENCH_DB = os.path.join(ROOT, "data", "benchmark.db")
RESULTS_JSON = os.path.join(ROOT, "benchmarks", "results.json")

APP_PORT = int(os.environ.get("BENCH_APP_PORT", "8181"))
MOCK_PORT = int(os.environ.get("BENCH_MOCK_PORT", "9199"))
APP_BASE = f"http://127.0.0.1:{APP_PORT}"
MOCK_BASE = f"http://127.0.0.1:{MOCK_PORT}"

# ---------------------------------------------------------------
# Mock target server (controlled, local, no internet)
# ---------------------------------------------------------------


class MockHandler(BaseHTTPRequestHandler):
    """Tiny JSON API used as the benchmark target."""

    def _send(self, code: int, body: bytes, content_type: str = "application/json") -> None:
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:  # noqa: N802 (stdlib naming)
        if self.path.startswith("/users"):
            body = json.dumps({
                "page": 1, "limit": 10,
                "data": {"user": {"name": "benchmark-user", "status": "active"}},
                "message": "success",
            }).encode("utf-8")
            self._send(200, body)
        else:
            self._send(404, b'{"error":"not found"}')

    def log_message(self, fmt: str, *args) -> None:  # keep the console quiet
        pass


class MockServer(ThreadingHTTPServer):
    """ThreadingHTTPServer with a listen backlog big enough for 20 workers.

    socketserver's default request_queue_size is 5: with 20 concurrent
    clients opening fresh connections, the backlog overflows and the OS
    refuses new connections - which would measure the mock server, not
    API Probe. 128 gives plenty of headroom.
    """

    request_queue_size = 128
    daemon_threads = True


def start_mock_server() -> MockServer:
    server = MockServer(("127.0.0.1", MOCK_PORT), MockHandler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server


# ---------------------------------------------------------------
# Application lifecycle
# ---------------------------------------------------------------


def find_java() -> str:
    """Locate a usable java executable (JAVA_HOME first, then PATH)."""
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = os.path.join(java_home, "bin", "java.exe" if os.name == "nt" else "java")
        if os.path.isfile(candidate):
            return candidate
    on_path = shutil.which("java")
    if on_path:
        return on_path
    raise SystemExit("java not found. Set JAVA_HOME or add java to PATH.")


def ensure_jar(skip_build: bool) -> None:
    if os.path.isfile(JAR):
        return
    if skip_build:
        raise SystemExit(f"Missing {JAR}. Build it first: mvnw.cmd -q -DskipTests package")
    print(f"[setup] {JAR} not found - building it now (mvnw -DskipTests package)...")
    mvnw = os.path.join(ROOT, "mvnw.cmd" if os.name == "nt" else "mvnw")
    result = subprocess.run([mvnw, "-q", "-DskipTests", "package"], cwd=ROOT)
    if result.returncode != 0 or not os.path.isfile(JAR):
        raise SystemExit("Maven build failed - cannot run benchmarks.")


def reset_benchmark_db() -> None:
    """Remove the previous benchmark database (WAL sidecar files too)."""
    for suffix in ("", "-wal", "-shm"):
        path = BENCH_DB + suffix
        if os.path.exists(path):
            os.remove(path)


def start_app() -> tuple[subprocess.Popen, str]:
    """Start the packaged JAR on APP_PORT with the dedicated benchmark DB."""
    log_path = os.path.join(tempfile.gettempdir(), "apiprobe-benchmark-app.log")
    log_file = open(log_path, "w", encoding="utf-8")
    env = os.environ.copy()
    env["DB_PATH"] = BENCH_DB
    env["PORT"] = str(APP_PORT)
    process = subprocess.Popen(
        [find_java(), "-jar", JAR],
        cwd=ROOT, env=env,
        stdout=log_file, stderr=subprocess.STDOUT,
    )
    return process, log_path


def wait_until_ready(timeout_s: int = 120) -> None:
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(f"{APP_BASE}/api/history?size=1", timeout=2) as response:
                if response.status == 200:
                    return
        except (urllib.error.URLError, OSError):
            time.sleep(0.5)
    raise SystemExit(f"API Probe did not become ready on {APP_PORT} within {timeout_s}s.")


def stop_app(process: subprocess.Popen) -> None:
    process.terminate()
    try:
        process.wait(timeout=15)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait(timeout=15)


# ---------------------------------------------------------------
# Synthetic history (benchmark 3)
# ---------------------------------------------------------------


def insert_synthetic_history(count: int) -> None:
    """Insert `count` synthetic rows directly into the benchmark database.

    The schema already exists (schema.sql ran during app startup). Rows are
    inserted with a separate sqlite3 connection; the app only reads them.
    """
    methods = ["GET", "POST", "PUT", "PATCH", "DELETE"]
    statuses = [200, 201, 400, 404, 500]
    base_time = _dt.datetime.now(_dt.timezone.utc)
    rows = []
    for i in range(count):
        executed_at = (base_time - _dt.timedelta(seconds=i)).strftime("%Y-%m-%dT%H:%M:%SZ")
        rows.append((
            methods[i % len(methods)],
            f"https://api.example.test/v1/resource/{i}",
            "[]", "[]", "NONE", None,
            statuses[i % len(statuses)],
            '{"Content-Type":["application/json"]}',
            None,
            10 + (i * 7) % 990,          # response_time_ms: deterministic spread 10..999
            256 + (i * 13) % 4096,       # response_size_bytes
            "[]", None, executed_at,
        ))
    connection = sqlite3.connect(BENCH_DB, timeout=30)
    try:
        connection.execute("PRAGMA busy_timeout=10000")
        connection.executemany(
            """
            INSERT INTO request_history
                (method, url, query_params, request_headers, body_type, request_body,
                 response_status, response_headers, response_body, response_time_ms,
                 response_size_bytes, assertion_results, error_message, executed_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            rows,
        )
        connection.commit()
    finally:
        connection.close()


# ---------------------------------------------------------------
# Measurement helpers
# ---------------------------------------------------------------


def percentile(values: list[float], p: float) -> float:
    """Nearest-rank percentile (no interpolation)."""
    if not values:
        return 0.0
    ordered = sorted(values)
    rank = max(1, math.ceil(p / 100.0 * len(ordered)))
    return ordered[rank - 1]


def summary(latencies: list[float]) -> dict:
    if not latencies:
        return {"count": 0, "avg_ms": 0.0, "p95_ms": 0.0, "min_ms": 0.0, "max_ms": 0.0}
    return {
        "count": len(latencies),
        "avg_ms": round(sum(latencies) / len(latencies), 2),
        "p95_ms": round(percentile(latencies, 95), 2),
        "min_ms": round(min(latencies), 2),
        "max_ms": round(max(latencies), 2),
    }


def post_execute(payload: dict, timeout_s: float = 30.0) -> tuple[bool, float, str]:
    """Send one request through API Probe.

    Returns (success, elapsed_ms, error). Success means HTTP 200 AND the
    backend reported responseReceived=true (a real answer from the target).
    """
    data = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(
        f"{APP_BASE}/api/requests/execute",
        data=data, headers={"Content-Type": "application/json"}, method="POST",
    )
    started = time.perf_counter()
    try:
        with urllib.request.urlopen(request, timeout=timeout_s) as response:
            body = json.loads(response.read().decode("utf-8"))
        elapsed_ms = (time.perf_counter() - started) * 1000.0
        if response.status == 200 and body.get("responseReceived"):
            return True, elapsed_ms, ""
        return False, elapsed_ms, body.get("errorMessage") or f"status={response.status}"
    except Exception as error:  # noqa: BLE001 - any transport failure counts as failed
        elapsed_ms = (time.perf_counter() - started) * 1000.0
        return False, elapsed_ms, str(error)


def get_history(page: int, size: int = 20, timeout_s: float = 30.0) -> tuple[bool, float, str]:
    started = time.perf_counter()
    try:
        with urllib.request.urlopen(
            f"{APP_BASE}/api/history?page={page}&size={size}", timeout=timeout_s
        ) as response:
            body = json.loads(response.read().decode("utf-8"))
        elapsed_ms = (time.perf_counter() - started) * 1000.0
        ok = response.status == 200 and len(body.get("content", [])) > 0
        return ok, elapsed_ms, "" if ok else "empty or unexpected page"
    except Exception as error:  # noqa: BLE001
        elapsed_ms = (time.perf_counter() - started) * 1000.0
        return False, elapsed_ms, str(error)


def direct_target_latency(samples: int = 200) -> dict:
    """Baseline: call the mock target directly, bypassing API Probe.

    The difference to the end-to-end numbers is API Probe's own overhead
    (JSON parsing, validation, assertions, SQLite history write).
    """
    latencies = []
    for _ in range(samples):
        started = time.perf_counter()
        with urllib.request.urlopen(f"{MOCK_BASE}/users?page=1&limit=10", timeout=10) as response:
            response.read()
        latencies.append((time.perf_counter() - started) * 1000.0)
    return summary(latencies)


def execute_payload() -> dict:
    return {
        "method": "GET",
        "url": f"{MOCK_BASE}/users?page=1&limit=10",
        "headers": [],
        "queryParams": [],
        "bodyType": "NONE",
        "auth": {"type": "NONE"},
        "assertions": [{"type": "STATUS_EQUALS", "expected": 200}],
        "timeoutMs": 10000,
        "storePayloads": False,
    }


# ---------------------------------------------------------------
# Benchmarks
# ---------------------------------------------------------------


def benchmark_sequential(total: int) -> dict:
    latencies, failures = [], []
    wall_started = time.perf_counter()
    for i in range(total):
        ok, elapsed, error = post_execute(execute_payload())
        if ok:
            latencies.append(elapsed)
        else:
            failures.append({"request": i, "error": error})
    wall_ms = (time.perf_counter() - wall_started) * 1000.0
    return {
        "requested": total,
        "completed": len(latencies),
        "failed": len(failures),
        "success_rate_percent": round(100.0 * len(latencies) / total, 2),
        "total_duration_ms": round(wall_ms, 2),
        "throughput_per_second": round(total / (wall_ms / 1000.0), 1),
        "latency": summary(latencies),
        "failures_sample": failures[:5],
    }


def benchmark_concurrent(total: int, workers: int) -> dict:
    latencies, failures = [], []
    lock = threading.Lock()

    def worker_task(index: int) -> None:
        ok, elapsed, error = post_execute(execute_payload())
        with lock:
            if ok:
                latencies.append(elapsed)
            else:
                failures.append({"request": index, "error": error})

    wall_started = time.perf_counter()
    with ThreadPoolExecutor(max_workers=workers) as pool:
        list(pool.map(worker_task, range(total)))
    wall_ms = (time.perf_counter() - wall_started) * 1000.0

    return {
        "requested": total,
        "workers": workers,
        "completed": len(latencies),
        "failed": len(failures),
        "success_rate_percent": round(100.0 * len(latencies) / total, 2),
        "total_duration_ms": round(wall_ms, 2),
        "throughput_per_second": round(total / (wall_ms / 1000.0), 1),
        "latency": summary(latencies),
        "failures_sample": failures[:5],
    }


def benchmark_history(pages: int, total_records: int, page_size: int = 20) -> dict:
    latencies, failures = [], []
    total_pages = max(1, total_records // page_size)
    for i in range(pages):
        page = (i * 37) % total_pages  # deterministic spread across all pages
        ok, elapsed, error = get_history(page, page_size)
        if ok:
            latencies.append(elapsed)
        else:
            failures.append({"page": page, "error": error})
    return {
        "queries": pages,
        "page_size": page_size,
        "completed": len(latencies),
        "failed": len(failures),
        "latency": summary(latencies),
        "failures_sample": failures[:5],
    }


# ---------------------------------------------------------------
# Environment info + main
# ---------------------------------------------------------------


def environment_info(java: str) -> dict:
    try:
        java_version = subprocess.run(
            [java, "-version"], capture_output=True, text=True, timeout=30
        ).stderr.splitlines()[0].strip()
    except Exception:  # noqa: BLE001
        java_version = "unknown"
    total_ram = "unknown"
    if os.name == "nt":
        try:
            import ctypes
            class MEMORYSTATUSEX(ctypes.Structure):
                _fields_ = [
                    ("dwLength", ctypes.c_ulong), ("dwMemoryLoad", ctypes.c_ulong),
                    ("ullTotalPhys", ctypes.c_ulonglong), ("ullAvailPhys", ctypes.c_ulonglong),
                    ("ullTotalPageFile", ctypes.c_ulonglong), ("ullAvailPageFile", ctypes.c_ulonglong),
                    ("ullTotalVirtual", ctypes.c_ulonglong), ("ullAvailVirtual", ctypes.c_ulonglong),
                    ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
                ]
            status = MEMORYSTATUSEX()
            status.dwLength = ctypes.sizeof(status)
            if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)):
                total_ram = f"{status.ullTotalPhys / (1024 ** 3):.1f} GB"
        except Exception:  # noqa: BLE001
            pass
    return {
        "os": platform.platform(),
        "cpu": platform.processor() or platform.machine(),
        "cpu_cores": os.cpu_count(),
        "ram": total_ram,
        "python": sys.version.split()[0],
        "java": java_version,
        "java_executable": java,
        "app_port": APP_PORT,
        "mock_port": MOCK_PORT,
        "database": BENCH_DB,
        "history_persistence": "enabled (every execution writes one request_history row; payload bodies not stored)",
    }


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="API Probe benchmark script")
    parser.add_argument("--requests", type=int, default=1000,
                        help="requests per execution benchmark (default 1000)")
    parser.add_argument("--workers", type=int, default=20,
                        help="concurrent workers for benchmark 2 (default 20)")
    parser.add_argument("--history-records", type=int, default=10000,
                        help="synthetic history records for benchmark 3 (default 10000)")
    parser.add_argument("--history-queries", type=int, default=500,
                        help="history page queries to measure (default 500)")
    parser.add_argument("--warmup", type=int, default=50,
                        help="warm-up requests excluded from measurements (default 50)")
    parser.add_argument("--skip-build", action="store_true",
                        help="fail instead of building the JAR when it is missing")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    java = find_java()
    ensure_jar(args.skip_build)

    print("[setup] starting mock target server on 127.0.0.1:%d ..." % MOCK_PORT)
    mock = start_mock_server()

    print("[setup] resetting benchmark database:", BENCH_DB)
    reset_benchmark_db()

    print("[setup] starting API Probe JAR (port %d, DB_PATH=%s) ..." % (APP_PORT, BENCH_DB))
    app, app_log = start_app()
    try:
        wait_until_ready()
        print("[setup] API Probe is ready (app log: %s)" % app_log)

        print("[setup] inserting %d synthetic history records ..." % args.history_records)
        insert_synthetic_history(args.history_records)
        print("[setup] synthetic records inserted.")

        results = {"environment": environment_info(java), "benchmarks": {}}

        # --- benchmark 3 first: runs against exactly the synthetic rows ---
        # (execute benchmarks append their own history rows afterwards, so
        #  this is the only point where the count is exactly 10,000.)
        # A few unmeasured queries warm up the query path first.
        for i in range(20):
            get_history(i % max(1, args.history_records // 20))
        print("[benchmark 3] history retrieval: %d queries x %d records ..." % (
            args.history_queries, args.history_records))
        results["benchmarks"]["history_retrieval"] = benchmark_history(
            args.history_queries, args.history_records)
        print("[benchmark 3] avg %.2f ms / p95 %.2f ms" % (
            results["benchmarks"]["history_retrieval"]["latency"]["avg_ms"],
            results["benchmarks"]["history_retrieval"]["latency"]["p95_ms"]))

        # --- warm-up (excluded from every measurement) -------------------
        print("[warmup] %d requests ..." % args.warmup)
        warmup_failures = sum(1 for _ in range(args.warmup)
                              if not post_execute(execute_payload())[0])
        print("[warmup] done (%d failures during warm-up)" % warmup_failures)
        results["warmup"] = {"requests": args.warmup, "failures": warmup_failures}

        # --- baseline: time spent waiting for the target server ----------
        print("[baseline] direct target latency (bypassing API Probe) ...")
        results["baseline_direct_target"] = direct_target_latency()
        print("[baseline] avg %.2f ms / p95 %.2f ms" % (
            results["baseline_direct_target"]["avg_ms"],
            results["baseline_direct_target"]["p95_ms"]))

        # --- benchmark 1: sequential execution ---------------------------
        print("[benchmark 1] sequential execution: %d requests ..." % args.requests)
        results["benchmarks"]["sequential_execution"] = benchmark_sequential(args.requests)
        seq = results["benchmarks"]["sequential_execution"]
        print("[benchmark 1] completed=%d failed=%d avg=%.2f ms p95=%.2f ms" % (
            seq["completed"], seq["failed"], seq["latency"]["avg_ms"], seq["latency"]["p95_ms"]))

        # --- benchmark 2: concurrent execution ---------------------------
        print("[benchmark 2] concurrent execution: %d requests / %d workers ..." % (
            args.requests, args.workers))
        results["benchmarks"]["concurrent_execution"] = benchmark_concurrent(
            args.requests, args.workers)
        conc = results["benchmarks"]["concurrent_execution"]
        print("[benchmark 2] completed=%d failed=%d avg=%.2f ms p95=%.2f ms duration=%.0f ms" % (
            conc["completed"], conc["failed"], conc["latency"]["avg_ms"],
            conc["latency"]["p95_ms"], conc["total_duration_ms"]))

        # --- overhead: end-to-end minus target wait ----------------------
        overhead_avg = round(
            results["benchmarks"]["sequential_execution"]["latency"]["avg_ms"]
            - results["baseline_direct_target"]["avg_ms"], 2)
        results["api_probe_overhead_estimate_ms"] = overhead_avg

        with open(RESULTS_JSON, "w", encoding="utf-8") as handle:
            json.dump(results, handle, indent=2)
        print("[done] results written to", RESULTS_JSON)
        return 0
    finally:
        stop_app(app)
        mock.shutdown()
        print("[setup] API Probe stopped.")


if __name__ == "__main__":
    sys.exit(main())
