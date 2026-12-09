#!/usr/bin/env python3
"""Public-API validation run for API Probe.

Sends a fixed suite of about 60 requests through the local API Probe
backend to three free public APIs:

    HTTPBin          https://httpbin.org
    JSONPlaceholder  https://jsonplaceholder.typicode.com
    DummyJSON        https://dummyjson.com

The suite covers all seven supported HTTP methods, headers, query
parameters, JSON bodies, bearer/basic/API-key authentication, response
assertions and expected 4xx/5xx statuses. Requests are sent strictly one
at a time with a delay, so this is a validation run, not a stress test.

The script starts the packaged JAR on a dedicated database
(data/public-validation.db), so the personal-use database is untouched.
It writes measured results to benchmarks/public-api-results.json.

Usage:
    python benchmarks/public_api_validation.py
    python benchmarks/public_api_validation.py --delay 0.7 --warmup 5
    python benchmarks/public_api_validation.py --help

Requires: JDK 21, the built JAR, and internet access to the three APIs.
No third-party Python packages are used.
"""
from __future__ import annotations

import argparse
import collections
import datetime as _dt
import json
import math
import os
import platform
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

# ---------------------------------------------------------------
# Layout and ports (loopback only)
# ---------------------------------------------------------------
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAR = os.path.join(ROOT, "target", "api-probe.jar")
VALIDATION_DB = os.path.join(ROOT, "data", "public-validation.db")
RESULTS_JSON = os.path.join(ROOT, "benchmarks", "public-api-results.json")

APP_PORT = int(os.environ.get("VALIDATION_APP_PORT", "8182"))
APP_BASE = f"http://127.0.0.1:{APP_PORT}"

HTTPBIN = "https://httpbin.org"
JSONPLACEHOLDER = "https://jsonplaceholder.typicode.com"
DUMMYJSON = "https://dummyjson.com"

# Demo credentials documented publicly by DummyJSON. They are not real
# accounts and are only used to exercise the authentication path.
DUMMYJSON_DEMO_USER = "emilys"
DUMMYJSON_DEMO_PASSWORD = "emilyspass"

# Transport errors that are worth retrying. A 4xx/5xx response is never
# retried: it is a valid answer from the target API.
TRANSIENT_ERROR_MARKERS = (
    "timed out",
    "timeout",
    "unknown host",
    "connection refused",
    "network error",
    "connection reset",
)


# ---------------------------------------------------------------
# Assertion helpers
# ---------------------------------------------------------------


def status(code: int) -> dict:
    return {"type": "STATUS_EQUALS", "expected": code}


def json_field(field: str, value) -> dict:
    return {"type": "JSON_FIELD_EQUALS", "field": field, "expected": value}


def body_contains(text: str) -> dict:
    return {"type": "BODY_CONTAINS", "expected": text}


def header_exists(name: str) -> dict:
    return {"type": "HEADER_EXISTS", "expected": name}


def response_below(ms: int) -> dict:
    return {"type": "RESPONSE_TIME_BELOW", "expected": ms}


def basic_auth(username: str, password: str) -> dict:
    return {"type": "BASIC", "username": username, "password": password}


def bearer_auth(token) -> dict:
    return {"type": "BEARER", "token": token}


def api_key_auth(name: str, value: str, location: str = "QUERY") -> dict:
    return {"type": "API_KEY", "keyName": name, "keyValue": value,
            "keyLocation": location}


NO_AUTH = {"type": "NONE"}


def kv(key: str, value) -> dict:
    return {"key": key, "value": str(value), "enabled": True}


def case(case_id: str, provider: str, method: str, url: str, expected_status: int,
         assertions: list[dict], *, headers=None, query=None, body=None,
         body_type="NONE", auth=None, timeout_ms=15000, note="",
         needs_login_token=False) -> dict:
    return {
        "id": case_id,
        "provider": provider,
        "method": method,
        "url": url,
        "expected_status": expected_status,
        "assertions": assertions,
        "headers": headers or [],
        "query": query or [],
        "body": body,
        "body_type": body_type,
        "auth": auth or NO_AUTH,
        "timeout_ms": timeout_ms,
        "note": note,
        "needs_login_token": needs_login_token,
    }


# ---------------------------------------------------------------
# The validation suite (61 measured requests)
# ---------------------------------------------------------------


def build_cases() -> list[dict]:
    cases: list[dict] = []

    # ------------------------------- HTTPBin (25) -------------------------------
    cases += [
        case("hb-get-args-1", "HTTPBin", "GET", f"{HTTPBIN}/get", 200, [
            status(200), json_field("args.foo", "bar"),
            json_field("args.repeat", "1"), header_exists("content-type"),
        ], query=[kv("foo", "bar"), kv("repeat", "1")],
            note="GET with repeated query parameters"),

        case("hb-get-args-2", "HTTPBin", "GET", f"{HTTPBIN}/get", 200, [
            status(200), json_field("args.foo", "bar"),
            json_field("args.repeat", "2"),
        ], query=[kv("foo", "bar"), kv("repeat", "2")]),

        case("hb-headers", "HTTPBin", "GET", f"{HTTPBIN}/headers", 200, [
            status(200), body_contains("validation-123"),
            header_exists("content-type"),
        ], headers=[kv("X-Validation", "validation-123")],
            note="Custom request header echoed by the target"),

        case("hb-user-agent", "HTTPBin", "GET", f"{HTTPBIN}/user-agent", 200, [
            status(200), body_contains("user-agent"),
            header_exists("content-type"),
        ]),

        case("hb-json", "HTTPBin", "GET", f"{HTTPBIN}/json", 200, [
            status(200), json_field("slideshow.author", "Yours Truly"),
        ]),

        case("hb-status-200", "HTTPBin", "GET", f"{HTTPBIN}/status/200", 200, [
            status(200),
        ]),

        case("hb-status-400", "HTTPBin", "GET", f"{HTTPBIN}/status/400", 400, [
            status(400),
        ], note="Expected 4xx, not a transport failure"),

        case("hb-status-401", "HTTPBin", "GET", f"{HTTPBIN}/status/401", 401, [
            status(401),
        ], note="Expected 4xx"),

        case("hb-status-404", "HTTPBin", "GET", f"{HTTPBIN}/status/404", 404, [
            status(404),
        ], note="Expected 4xx"),

        case("hb-status-418", "HTTPBin", "GET", f"{HTTPBIN}/status/418", 418, [
            status(418), body_contains("teapot"),
        ], note="Expected 4xx with a body"),

        case("hb-status-500", "HTTPBin", "GET", f"{HTTPBIN}/status/500", 500, [
            status(500),
        ], note="Expected 5xx response"),

        case("hb-post", "HTTPBin", "POST", f"{HTTPBIN}/post", 200, [
            status(200), json_field("json.name", "api-probe"),
            json_field("json.value", 42), json_field("method", "POST"),
        ], body_type="JSON", body=json.dumps({"name": "api-probe", "value": 42}),
            note="JSON body round-trip"),

        case("hb-put", "HTTPBin", "PUT", f"{HTTPBIN}/put", 200, [
            status(200), json_field("method", "PUT"),
        ], body_type="JSON", body=json.dumps({"name": "api-probe"})),

        case("hb-patch", "HTTPBin", "PATCH", f"{HTTPBIN}/patch", 200, [
            status(200), json_field("method", "PATCH"),
        ], body_type="JSON", body=json.dumps({"name": "api-probe"})),

        case("hb-delete", "HTTPBin", "DELETE", f"{HTTPBIN}/delete", 200, [
            status(200), json_field("method", "DELETE"),
        ], body_type="JSON", body=json.dumps({"name": "api-probe"})),

        case("hb-head", "HTTPBin", "HEAD", f"{HTTPBIN}/status/200", 200, [
            status(200),
        ], note="HEAD has no response body"),

        case("hb-options", "HTTPBin", "OPTIONS", f"{HTTPBIN}/anything", 200, [
            status(200),
        ]),

        case("hb-basic-ok", "HTTPBin", "GET",
             f"{HTTPBIN}/basic-auth/alice/secret", 200, [
                 status(200), json_field("authenticated", True),
                 json_field("user", "alice"),
             ], auth=basic_auth("alice", "secret"),
             note="Basic authentication success"),

        case("hb-basic-wrong", "HTTPBin", "GET",
             f"{HTTPBIN}/basic-auth/alice/secret", 401, [
                 status(401),
             ], auth=basic_auth("alice", "wrong"),
             note="Expected 401 for wrong Basic credentials"),

        case("hb-bearer-ok", "HTTPBin", "GET", f"{HTTPBIN}/bearer", 200, [
            status(200), json_field("authenticated", True),
            json_field("token", "validation-token-123"),
        ], auth=bearer_auth("validation-token-123"),
            note="Bearer authentication success"),

        case("hb-bearer-missing", "HTTPBin", "GET", f"{HTTPBIN}/bearer", 401, [
            status(401),
        ], note="Expected 401 when no bearer token is sent"),

        case("hb-api-key-query", "HTTPBin", "GET", f"{HTTPBIN}/get", 200, [
            status(200), json_field("args.api_key", "secret-123"),
        ], auth=api_key_auth("api_key", "secret-123", "QUERY"),
            note="API key placed in the query string"),

        case("hb-redirect", "HTTPBin", "GET", f"{HTTPBIN}/redirect/1", 302, [
            status(302), header_exists("location"),
        ], note="API Probe does not follow redirects"),

        case("hb-delay", "HTTPBin", "GET", f"{HTTPBIN}/delay/1", 200, [
            status(200), response_below(10000),
        ], note="One-second target delay; response-time assertion"),

        case("hb-response-headers", "HTTPBin", "GET",
             f"{HTTPBIN}/response-headers", 200, [
                 status(200), header_exists("X-Validation"),
                 json_field("X-Validation", "passed"),
             ], query=[kv("X-Validation", "passed")],
             note="Target sets a custom response header"),
    ]

    # --------------------------- JSONPlaceholder (15) ---------------------------
    cases += [
        case("jp-post-1", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/posts/1", 200, [
                 status(200), json_field("userId", 1), json_field("id", 1),
                 header_exists("content-type"),
             ]),

        case("jp-posts", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/posts", 200, [
                 status(200), body_contains("userId"),
                 header_exists("content-type"),
             ]),

        case("jp-posts-filter", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/posts", 200, [
                 status(200), body_contains('"userId": 2'),
             ], query=[kv("userId", 2)],
             note="Query filter reflected in the response"),

        case("jp-comments-filter", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/comments", 200, [
                 status(200), body_contains('"postId": 1'),
             ], query=[kv("postId", 1)]),

        case("jp-user-1", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/users/1", 200, [
                 status(200), json_field("username", "Bret"),
                 json_field("id", 1),
             ]),

        case("jp-album-1", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/albums/1", 200, [
                 status(200), json_field("id", 1), json_field("userId", 1),
             ]),

        case("jp-photo-1", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/photos/1", 200, [
                 status(200), json_field("id", 1),
                 json_field("albumId", 1),
             ]),

        case("jp-todo-1", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/todos/1", 200, [
                 status(200), json_field("id", 1),
                 json_field("completed", False),
             ]),

        case("jp-create", "JSONPlaceholder", "POST",
             f"{JSONPLACEHOLDER}/posts", 201, [
                 status(201), json_field("title", "api-probe"),
                 json_field("userId", 1),
             ], body_type="JSON",
             body=json.dumps({"title": "api-probe", "body": "validation",
                              "userId": 1}),
             note="Create returns 201"),

        case("jp-put", "JSONPlaceholder", "PUT",
             f"{JSONPLACEHOLDER}/posts/1", 200, [
                 status(200), json_field("title", "updated"),
             ], body_type="JSON",
             body=json.dumps({"id": 1, "title": "updated", "body": "validation",
                              "userId": 1})),

        case("jp-patch", "JSONPlaceholder", "PATCH",
             f"{JSONPLACEHOLDER}/posts/1", 200, [
                 status(200), json_field("title", "patched"),
             ], body_type="JSON", body=json.dumps({"title": "patched"})),

        case("jp-delete", "JSONPlaceholder", "DELETE",
             f"{JSONPLACEHOLDER}/posts/1", 200, [
                 status(200),
             ], note="Demo API returns 200 for delete"),

        case("jp-head", "JSONPlaceholder", "HEAD",
             f"{JSONPLACEHOLDER}/posts/1", 200, [
                 status(200),
             ]),

        case("jp-missing-post", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/posts/999999", 404, [
                 status(404),
             ], note="Expected 404 for a missing resource"),

        case("jp-unknown-path", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/unknown-path", 404, [
                 status(404),
             ], note="Expected 404 for an unknown path"),
    ]

    # ------------------------------- DummyJSON (21) -----------------------------
    cases += [
        case("dj-product-1", "DummyJSON", "GET",
             f"{DUMMYJSON}/products/1", 200, [
                 status(200), json_field("id", 1), body_contains("title"),
                 header_exists("content-type"),
             ]),

        case("dj-products-limit", "DummyJSON", "GET",
             f"{DUMMYJSON}/products", 200, [
                 status(200), json_field("limit", 3),
                 json_field("total", 194),
             ], query=[kv("limit", 3)]),

        case("dj-products-search", "DummyJSON", "GET",
             f"{DUMMYJSON}/products/search", 200, [
                 status(200), json_field("limit", 3), body_contains("products"),
             ], query=[kv("q", "phone"), kv("limit", 3)],
             note="Search with two query parameters"),

        case("dj-product-categories", "DummyJSON", "GET",
             f"{DUMMYJSON}/products/categories", 200, [
                 status(200), body_contains("slug"),
             ]),

        case("dj-user-1", "DummyJSON", "GET",
             f"{DUMMYJSON}/users/1", 200, [
                 status(200), json_field("id", 1),
                 json_field("username", "emilys"),
             ]),

        case("dj-users-limit", "DummyJSON", "GET",
             f"{DUMMYJSON}/users", 200, [
                 status(200), json_field("limit", 2),
             ], query=[kv("limit", 2)]),

        case("dj-post-1", "DummyJSON", "GET",
             f"{DUMMYJSON}/posts/1", 200, [
                 status(200), json_field("id", 1), body_contains("userId"),
             ]),

        case("dj-posts-limit", "DummyJSON", "GET",
             f"{DUMMYJSON}/posts", 200, [
                 status(200), json_field("limit", 2),
             ], query=[kv("limit", 2)]),

        case("dj-comments-limit", "DummyJSON", "GET",
             f"{DUMMYJSON}/comments", 200, [
                 status(200), json_field("limit", 2),
             ], query=[kv("limit", 2)]),

        case("dj-todo-1", "DummyJSON", "GET",
             f"{DUMMYJSON}/todos/1", 200, [
                 status(200), json_field("id", 1),
                 json_field("completed", False),
             ]),

        case("dj-quote-random", "DummyJSON", "GET",
             f"{DUMMYJSON}/quotes/random", 200, [
                 status(200), body_contains("quote"),
                 header_exists("content-type"),
             ]),

        case("dj-recipe-1", "DummyJSON", "GET",
             f"{DUMMYJSON}/recipes/1", 200, [
                 status(200), json_field("id", 1),
                 body_contains("ingredients"),
             ]),

        case("dj-create", "DummyJSON", "POST",
             f"{DUMMYJSON}/posts/add", 201, [
                 status(201), json_field("title", "api-probe"),
                 json_field("userId", 1),
             ], body_type="JSON",
             body=json.dumps({"title": "api-probe", "userId": 1}),
             note="Create returns 201"),

        case("dj-put", "DummyJSON", "PUT",
             f"{DUMMYJSON}/posts/1", 200, [
                 status(200), json_field("title", "updated"),
             ], body_type="JSON", body=json.dumps({"title": "updated"})),

        case("dj-patch", "DummyJSON", "PATCH",
             f"{DUMMYJSON}/posts/1", 200, [
                 status(200), json_field("title", "patched"),
             ], body_type="JSON", body=json.dumps({"title": "patched"})),

        case("dj-delete", "DummyJSON", "DELETE",
             f"{DUMMYJSON}/posts/1", 200, [
                 status(200), json_field("id", 1),
                 json_field("isDeleted", True),
             ]),

        case("dj-head", "DummyJSON", "HEAD",
             f"{DUMMYJSON}/products/1", 200, [
                 status(200),
             ]),

        case("dj-missing-product", "DummyJSON", "GET",
             f"{DUMMYJSON}/products/999999", 404, [
                 status(404), body_contains("not found"),
             ], note="Expected 404 for a missing resource"),

        case("dj-login", "DummyJSON", "POST",
             f"{DUMMYJSON}/auth/login", 200, [
                 status(200), json_field("username", DUMMYJSON_DEMO_USER),
                 body_contains("accessToken"),
             ], body_type="JSON",
             body=json.dumps({"username": DUMMYJSON_DEMO_USER,
                              "password": DUMMYJSON_DEMO_PASSWORD}),
             note="Login returns an access token"),

        case("dj-auth-me", "DummyJSON", "GET",
             f"{DUMMYJSON}/auth/me", 200, [
                 status(200), json_field("username", DUMMYJSON_DEMO_USER),
             ], auth=bearer_auth(None), needs_login_token=True,
             note="Bearer token captured from the login response"),

        case("dj-auth-me-missing", "DummyJSON", "GET",
             f"{DUMMYJSON}/auth/me", 401, [
                 status(401), body_contains("Access Token is required"),
             ], note="Expected 401 without a token"),
    ]

    return cases


def build_warmup_cases() -> list[dict]:
    return [
        case("warmup-httpbin", "HTTPBin", "GET", f"{HTTPBIN}/get", 200,
             [status(200)]),
        case("warmup-jsonplaceholder", "JSONPlaceholder", "GET",
             f"{JSONPLACEHOLDER}/posts/1", 200, [status(200)]),
        case("warmup-dummyjson", "DummyJSON", "GET",
             f"{DUMMYJSON}/products/1", 200, [status(200)]),
        case("warmup-status", "HTTPBin", "GET", f"{HTTPBIN}/status/200", 200,
             [status(200)]),
        case("warmup-post", "JSONPlaceholder", "POST",
             f"{JSONPLACEHOLDER}/posts", 201, [status(201)],
             body_type="JSON", body=json.dumps({"title": "warmup"})),
    ]


# ---------------------------------------------------------------
# Application lifecycle
# ---------------------------------------------------------------


def find_java() -> str:
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = os.path.join(
            java_home, "bin", "java.exe" if os.name == "nt" else "java")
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
        raise SystemExit(
            f"Missing {JAR}. Build it first: mvnw.cmd -q -DskipTests package")
    print(f"[setup] {JAR} not found - building it now ...")
    mvnw = os.path.join(ROOT, "mvnw.cmd" if os.name == "nt" else "mvnw")
    result = subprocess.run([mvnw, "-q", "-DskipTests", "package"], cwd=ROOT)
    if result.returncode != 0 or not os.path.isfile(JAR):
        raise SystemExit("Maven build failed - cannot run validation.")


def reset_validation_db() -> None:
    for suffix in ("", "-wal", "-shm"):
        path = VALIDATION_DB + suffix
        if os.path.exists(path):
            os.remove(path)


def start_app() -> tuple[subprocess.Popen, str]:
    log_path = os.path.join(tempfile.gettempdir(),
                            "apiprobe-public-validation.log")
    log_file = open(log_path, "w", encoding="utf-8")
    env = os.environ.copy()
    env["DB_PATH"] = VALIDATION_DB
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
            with urllib.request.urlopen(
                    f"{APP_BASE}/api/history?size=1", timeout=2) as response:
                if response.status == 200:
                    return
        except (urllib.error.URLError, OSError):
            time.sleep(0.5)
    raise SystemExit(
        f"API Probe did not become ready on {APP_PORT} within {timeout_s}s.")


def stop_app(process: subprocess.Popen) -> None:
    process.terminate()
    try:
        process.wait(timeout=15)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait(timeout=15)


# ---------------------------------------------------------------
# Execution helpers
# ---------------------------------------------------------------


def to_payload(spec: dict, auth: dict) -> dict:
    return {
        "method": spec["method"],
        "url": spec["url"],
        "headers": spec["headers"],
        "queryParams": spec["query"],
        "bodyType": spec["body_type"],
        "body": spec["body"],
        "formFields": [],
        "auth": auth,
        "assertions": spec["assertions"],
        "timeoutMs": spec["timeout_ms"],
        "storePayloads": False,
    }


def call_api_probe(payload: dict, timeout_s: float) -> dict:
    data = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(
        f"{APP_BASE}/api/requests/execute",
        data=data,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=timeout_s) as response:
        return json.loads(response.read().decode("utf-8"))


def is_transient(message) -> bool:
    text = (message or "").lower()
    return any(marker in text for marker in TRANSIENT_ERROR_MARKERS)


def percentile(values: list[float], p: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    rank = max(1, math.ceil(p / 100.0 * len(ordered)))
    return ordered[rank - 1]


def latency_summary(values: list[float]) -> dict:
    if not values:
        return {"count": 0, "avg_ms": 0.0, "p95_ms": 0.0,
                "min_ms": 0.0, "max_ms": 0.0}
    return {
        "count": len(values),
        "avg_ms": round(sum(values) / len(values), 2),
        "p95_ms": round(percentile(values, 95), 2),
        "min_ms": round(min(values), 2),
        "max_ms": round(max(values), 2),
    }


def execute_case(spec: dict, *, retries: int,
                 request_timeout: float, login_token) -> dict:
    auth = dict(spec["auth"])
    if spec["needs_login_token"]:
        if not login_token:
            return {
                "id": spec["id"], "provider": spec["provider"],
                "method": spec["method"], "url": spec["url"],
                "expected_status": spec["expected_status"],
                "skipped": True,
                "skip_reason": "login did not return an access token",
                "note": spec["note"],
            }
        auth["token"] = login_token

    payload = to_payload(spec, auth)
    started = time.perf_counter()
    attempts = 0
    while True:
        attempts += 1
        try:
            response = call_api_probe(payload, request_timeout)
        except urllib.error.HTTPError as error:
            detail = error.read().decode("utf-8", "replace")
            return _api_probe_error(spec, error.code, detail, attempts)
        except Exception as error:  # noqa: BLE001 - local API Probe call failed
            if attempts <= retries:
                time.sleep(1.5 * attempts)
                continue
            return _transport_error(spec, str(error), attempts,
                                    (time.perf_counter() - started) * 1000.0)

        if (not response.get("responseReceived")
                and is_transient(response.get("errorMessage"))
                and attempts <= retries):
            time.sleep(1.5 * attempts)
            continue
        result = _build_result(spec, response, attempts,
                               (time.perf_counter() - started) * 1000.0)
        if spec["id"] == "dj-login" and result["response_received"]:
            # Keep the demo token only in memory so the follow-up /auth/me
            # request can use it. It is removed before results are written.
            try:
                result["_access_token"] = json.loads(
                    response.get("body") or "{}").get("accessToken")
            except (ValueError, TypeError):
                result["_access_token"] = None
        return result


def _build_result(spec: dict, response: dict, attempts: int,
                  round_trip_ms: float) -> dict:
    received = bool(response.get("responseReceived"))
    actual_status = response.get("statusCode")
    tests = response.get("testResults") or []
    assertions = [{
        "type": item.get("type"),
        "field": item.get("field"),
        "expected": item.get("expected"),
        "actual": item.get("actual"),
        "passed": bool(item.get("passed")),
        "message": item.get("message"),
    } for item in tests]
    all_passed = received and bool(assertions) and all(
        item["passed"] for item in assertions)
    expected_match = received and actual_status == spec["expected_status"]
    return {
        "id": spec["id"], "provider": spec["provider"],
        "method": spec["method"], "url": spec["url"],
        "expected_status": spec["expected_status"],
        "note": spec["note"],
        "attempts": attempts,
        "response_received": received,
        "status": actual_status,
        "status_text": response.get("statusText"),
        "latency_ms": response.get("responseTimeMs") if received else None,
        "round_trip_ms": round(round_trip_ms, 2),
        "body_bytes": response.get("responseSizeBytes"),
        "content_type": response.get("contentType"),
        "error": response.get("errorMessage"),
        "expected_match": expected_match,
        "all_assertions_passed": all_passed,
        "request_passed": expected_match and all_passed,
        "assertions": assertions,
    }


def _transport_error(spec: dict, message: str, attempts: int,
                     round_trip_ms: float) -> dict:
    return {
        "id": spec["id"], "provider": spec["provider"],
        "method": spec["method"], "url": spec["url"],
        "expected_status": spec["expected_status"],
        "note": spec["note"], "attempts": attempts,
        "response_received": False, "status": None, "status_text": None,
        "latency_ms": None, "round_trip_ms": round(round_trip_ms, 2),
        "body_bytes": None, "content_type": None, "error": message,
        "expected_match": False, "all_assertions_passed": False,
        "request_passed": False, "assertions": [],
    }


def _api_probe_error(spec: dict, code: int, detail: str,
                     attempts: int) -> dict:
    return {
        "id": spec["id"], "provider": spec["provider"],
        "method": spec["method"], "url": spec["url"],
        "expected_status": spec["expected_status"],
        "note": spec["note"], "attempts": attempts,
        "response_received": False, "status": None, "status_text": None,
        "latency_ms": None, "round_trip_ms": None,
        "body_bytes": None, "content_type": None,
        "error": f"API Probe rejected the request (HTTP {code}): {detail[:300]}",
        "expected_match": False, "all_assertions_passed": False,
        "request_passed": False, "assertions": [],
    }


# ---------------------------------------------------------------
# Reporting
# ---------------------------------------------------------------


def summarize(results: list[dict]) -> dict:
    executed = [r for r in results if not r.get("skipped")]
    total = len(executed)
    received = sum(1 for r in executed if r["response_received"])
    transport_errors = total - received
    expected_match = sum(1 for r in executed if r["expected_match"])
    request_passed = sum(1 for r in executed if r["request_passed"])

    assertions_total = sum(len(r["assertions"]) for r in executed)
    assertions_passed = sum(
        1 for r in executed for a in r["assertions"] if a["passed"])

    latencies = [
        float(r["latency_ms"]) for r in executed
        if r["response_received"] and r["latency_ms"] is not None
    ]
    round_trips = [
        float(r["round_trip_ms"]) for r in executed
        if r["round_trip_ms"] is not None
    ]

    status_counts = collections.Counter()
    for r in executed:
        if r["response_received"] and r["status"] is not None:
            status_counts[str(r["status"])] += 1
        else:
            status_counts["transport_error"] += 1

    def rate(part: int, whole: int) -> float:
        return round(100.0 * part / whole, 2) if whole else 0.0

    return {
        "requests_total": total,
        "requests_skipped": len(results) - total,
        "responses_received": received,
        "transport_errors": transport_errors,
        "execution_success_rate_percent": rate(received, total),
        "expected_status_match": expected_match,
        "expected_status_match_rate_percent": rate(expected_match, total),
        "requests_passed": request_passed,
        "request_pass_rate_percent": rate(request_passed, total),
        "assertions_total": assertions_total,
        "assertions_passed": assertions_passed,
        "assertion_pass_rate_percent": rate(assertions_passed, assertions_total),
        "latency_ms": latency_summary(latencies),
        "client_round_trip_ms": latency_summary(round_trips),
        "status_distribution": dict(sorted(status_counts.items())),
    }


def group_summary(results: list[dict], key: str) -> dict:
    groups = collections.defaultdict(list)
    for result in results:
        groups[result[key]].append(result)
    summary = {}
    for name, items in sorted(groups.items()):
        executed = [r for r in items if not r.get("skipped")]
        latencies = [
            float(r["latency_ms"]) for r in executed
            if r["response_received"] and r["latency_ms"] is not None
        ]
        assertions_total = sum(len(r["assertions"]) for r in executed)
        assertions_passed = sum(
            1 for r in executed for a in r["assertions"] if a["passed"])
        summary[name] = {
            "requests": len(items),
            "responses_received": sum(
                1 for r in executed if r["response_received"]),
            "requests_passed": sum(
                1 for r in executed if r["request_passed"]),
            "assertions_total": assertions_total,
            "assertions_passed": assertions_passed,
            "latency_ms": latency_summary(latencies),
        }
    return summary


def assertion_summary(results: list[dict]) -> dict:
    totals = collections.Counter()
    passed = collections.Counter()
    for result in results:
        for assertion in result["assertions"]:
            totals[assertion["type"]] += 1
            if assertion["passed"]:
                passed[assertion["type"]] += 1
    return {
        name: {"passed": passed[name], "total": totals[name]}
        for name in sorted(totals)
    }


def expected_non_2xx(results: list[dict]) -> list[dict]:
    items = []
    for result in results:
        if result.get("skipped"):
            continue
        if 300 <= result["expected_status"]:
            items.append({
                "id": result["id"],
                "expected_status": result["expected_status"],
                "actual_status": result["status"],
                "response_received": result["response_received"],
                "matched": result["expected_match"],
                "note": result["note"],
            })
    return items


def total_ram_gb() -> str:
    try:
        if os.name == "nt":
            import ctypes

            class MemoryStatusEx(ctypes.Structure):
                _fields_ = [
                    ("dwLength", ctypes.c_ulong),
                    ("dwMemoryLoad", ctypes.c_ulong),
                    ("ullTotalPhys", ctypes.c_ulonglong),
                    ("ullAvailPhys", ctypes.c_ulonglong),
                    ("ullTotalPageFile", ctypes.c_ulonglong),
                    ("ullAvailPageFile", ctypes.c_ulonglong),
                    ("ullTotalVirtual", ctypes.c_ulonglong),
                    ("ullAvailVirtual", ctypes.c_ulonglong),
                    ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
                ]

            status = MemoryStatusEx()
            status.dwLength = ctypes.sizeof(MemoryStatusEx)
            ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status))
            return f"{round(status.ullTotalPhys / (1024 ** 3), 1)} GB"

        page_size = os.sysconf("SC_PAGE_SIZE")
        pages = os.sysconf("SC_PHYS_PAGES")
        return f"{round(page_size * pages / (1024 ** 3), 1)} GB"
    except (AttributeError, ValueError, OSError):
        return "unknown"


def environment_info(java: str) -> dict:
    total_ram = total_ram_gb()
    try:
        java_version = subprocess.run(
            [java, "-version"], capture_output=True, text=True,
            timeout=15).stderr.splitlines()[0]
    except Exception:  # noqa: BLE001
        java_version = "unknown"
    return {
        "os": platform.platform(),
        "cpu": platform.processor() or "unknown",
        "cpu_cores": os.cpu_count(),
        "ram": total_ram,
        "python": sys.version.split()[0],
        "java": java_version,
        "app_port": APP_PORT,
        "database": os.path.relpath(VALIDATION_DB, ROOT).replace("\\", "/"),
    }


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Validate API Probe against free public APIs")
    parser.add_argument("--delay", type=float, default=0.5,
                        help="seconds between requests (default 0.5)")
    parser.add_argument("--warmup", type=int, default=5,
                        help="unmeasured warm-up requests (default 5)")
    parser.add_argument("--retries", type=int, default=2,
                        help="retries for transient transport errors only "
                             "(default 2)")
    parser.add_argument("--request-timeout", type=float, default=30.0,
                        help="client timeout for one API Probe call "
                             "(default 30 s)")
    parser.add_argument("--skip-build", action="store_true",
                        help="fail instead of building a missing JAR")
    parser.add_argument("--output", default=RESULTS_JSON,
                        help="path for the JSON result file")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    java = find_java()
    ensure_jar(args.skip_build)

    print("[setup] resetting validation database:", VALIDATION_DB)
    reset_validation_db()

    print("[setup] starting API Probe JAR (port %d, DB_PATH=%s) ..."
          % (APP_PORT, VALIDATION_DB))
    app, app_log = start_app()
    try:
        wait_until_ready()
        print("[setup] API Probe is ready (app log: %s)" % app_log)

        print("[warmup] %d requests (excluded from measurements) ..."
              % args.warmup)
        for spec in build_warmup_cases()[:max(0, args.warmup)]:
            execute_case(spec, retries=0,
                         request_timeout=args.request_timeout,
                         login_token=None)
            time.sleep(args.delay)

        cases = build_cases()
        print("[run] %d measured requests, sequential, %.1f s apart ..."
              % (len(cases), args.delay))

        results = []
        login_token = None
        for index, spec in enumerate(cases, start=1):
            result = execute_case(
                spec, retries=args.retries,
                request_timeout=args.request_timeout, login_token=login_token)

            if spec["id"] == "dj-login":
                # Capture the demo token in memory only; it is never written
                # to the result file or persisted by API Probe.
                login_token = result.pop("_access_token", None)

            results.append(result)

            mark = "PASS" if result.get("request_passed") else (
                "SKIP" if result.get("skipped") else "FAIL")
            print("[%02d/%02d] %-22s %-6s %-7s %s"
                  % (index, len(cases), spec["id"], spec["method"], mark,
                     result.get("status") or result.get("error") or ""))
            time.sleep(args.delay)

        summary = summarize(results)
        output = {
            "generated_at": _dt.datetime.now(_dt.timezone.utc)
                            .strftime("%Y-%m-%dT%H:%M:%SZ"),
            "environment": environment_info(java),
            "config": {
                "delay_seconds": args.delay,
                "warmup_requests": args.warmup,
                "retries_transport_only": args.retries,
                "api_probe_request_timeout_ms": 15000,
                "concurrency": 1,
                "history_persistence": "enabled, payload bodies not stored",
            },
            "summary": summary,
            "providers": group_summary(results, "provider"),
            "methods": group_summary(results, "method"),
            "assertions": assertion_summary(results),
            "expected_non_2xx": expected_non_2xx(results),
            "tests": results,
        }

        with open(args.output, "w", encoding="utf-8") as handle:
            json.dump(output, handle, indent=2, ensure_ascii=False)
        print("[done] results written to", args.output)

        print("\n[summary] requests=%d responses=%d transport_errors=%d"
              % (summary["requests_total"], summary["responses_received"],
                 summary["transport_errors"]))
        print("[summary] execution success=%.2f%% expected-status match=%.2f%%"
              % (summary["execution_success_rate_percent"],
                 summary["expected_status_match_rate_percent"]))
        print("[summary] assertion pass=%.2f%% (%d/%d)"
              % (summary["assertion_pass_rate_percent"],
                 summary["assertions_passed"], summary["assertions_total"]))
        print("[summary] latency avg=%.2f ms p95=%.2f ms"
              % (summary["latency_ms"]["avg_ms"],
                 summary["latency_ms"]["p95_ms"]))
        return 0
    finally:
        stop_app(app)
        print("[setup] API Probe stopped.")


if __name__ == "__main__":
    sys.exit(main())
