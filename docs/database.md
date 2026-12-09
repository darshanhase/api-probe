# Database

API Probe stores everything in one local SQLite file
(`data/apiprobe.db`, override with the `DB_PATH` environment variable).
The schema lives in `src/main/resources/schema.sql` and is applied
idempotently (`CREATE TABLE IF NOT EXISTS`) on every startup.

## Why SQLite?

- **Zero administration**: no separate server to install, start or
  secure — the database is one file next to the JAR. That fits a
  single-user local tool perfectly.
- **Portable**: the whole application state can be backed up by copying
  one file.
- **Enough concurrency**: SQLite allows many simultaneous readers and
  one writer at a time. A person clicking "Send" produces one write at
  a time; the 20-worker benchmark still completed 1,000/1,000 executions
  (see `docs/benchmark-results.md`).
- **Type-safe enough**: real columns for ids/status/timestamps, JSON
  text for the flexible parts (headers, assertions, variables).

## Why JdbcTemplate instead of Hibernate/JPA?

- The schema is tiny (4 tables) and every query is simple CRUD or a
  filtered page — an ORM's mapping machinery would hide more than it helps.
- **Explicit SQL is learnable**: a beginner can read `HistoryRepository`
  and see exactly what runs. This project is also a learning tool.
- No entity-state surprises (detached entities, lazy-loading failures,
  N+1 queries) to debug while studying HTTP execution.
- `JdbcTemplate` still gives us parameter binding (SQL-injection safe),
  generated-key handling and row mapping.
- The rows map to immutable Java **records** (`HistoryEntry`,
  `SavedRequest`, …), which read naturally for database data.

## Schema

```text
request_history                     collections
-------------------------------     -------------------------------
id                  PK AUTOINCREMENT id                  PK AUTOINCREMENT
method              TEXT NOT NULL    name                TEXT NOT NULL
url                 TEXT NOT NULL    description         TEXT
query_params        TEXT (JSON)      created_at          TEXT NOT NULL
request_headers     TEXT (JSON)      updated_at          TEXT NOT NULL
body_type           TEXT
request_body        TEXT (nullable)
response_status     INTEGER (nullable)
response_headers    TEXT (JSON, nullable)
response_body       TEXT (nullable)
response_time_ms    INTEGER
response_size_bytes INTEGER
assertion_results   TEXT (JSON)
error_message       TEXT
executed_at         TEXT NOT NULL

saved_requests                      environments
-------------------------------     -------------------------------
id                  PK AUTOINCREMENT id                  PK AUTOINCREMENT
collection_id       FK -> collections.id   name                TEXT NOT NULL
name                TEXT NOT NULL    variables           TEXT (JSON)
method              TEXT             created_at          TEXT NOT NULL
url                 TEXT             updated_at          TEXT NOT NULL
headers             TEXT (JSON)
query_params        TEXT (JSON)
body_type           TEXT
request_body        TEXT
auth_config         TEXT (JSON, no secrets)
assertions          TEXT (JSON)
created_at          TEXT NOT NULL
updated_at          TEXT NOT NULL
```

ER diagram (only the relationship that matters):

```text
+---------------------+        1        *  +----------------------+
|    collections      | ------------------ |   saved_requests     |
|  id (PK)            |   ON DELETE CASCADE|  id (PK)             |
|  name               |                    |  collection_id (FK)  |
|  description        |                    |  name, method, url.. |
+---------------------+                    +----------------------+

request_history  : standalone log (no FKs) - one row per execution
environments     : standalone (no FKs) - variables stored as JSON
```

### Keys and relationships

- **Primary keys**: `INTEGER PRIMARY KEY AUTOINCREMENT` on every table.
  `AUTOINCREMENT` guarantees monotonically increasing ids (SQLite
  otherwise may reuse the id of a deleted max row).
- **Foreign key**: `saved_requests.collection_id → collections.id` with
  `ON DELETE CASCADE`. Deleting a collection removes its saved requests.
  Verified by `RepositoryIntegrationTest.deletingACollectionDeletesItsSavedRequests`.
- **One-to-many**: one collection has many saved requests.

### Nullable by design

- `request_history.response_status` is nullable: a network failure means
  *no HTTP response was ever received*, so there is no status to store.
- `request_body` / `response_body` are nullable because payload storage
  is opt-in (`storePayloads`). Default: bodies are **not** saved.

## Indexes

| Index | Serves |
|---|---|
| `idx_history_executed_at (executed_at DESC, id DESC)` | Default history sort (newest first), stable order for equal timestamps. |
| `idx_history_method` | `?method=GET` filter. |
| `idx_history_status` | `?status=200` filter. |
| `idx_saved_requests_collection` | Listing requests of one collection. |

Benchmark 3 (10,000 rows, pages of 20) averaged 12.75 ms per query —
pagination + these indexes keep reads fast.

## Parameterized queries (SQL injection prevention)

Every repository statement uses `?` placeholders bound by JdbcTemplate.
User input is never concatenated into SQL. Three subtleties:

1. **Sort columns can't be parameters**, so `HistoryRepository` maps the
   frontend's sort field through a whitelist
   (`executedAt → executed_at`, `responseTimeMs → response_time_ms`,
   `statusCode → response_status`). Unknown values are rejected by
   `HistoryService` with a 400 before SQL is even built.
2. **LIKE wildcards are escaped**: a search for `100%` must not match
   everything, so `\`, `%` and `_` are escaped and `ESCAPE '\'` is used.
3. **Generated keys** are read from the same statement via
   `Statement.RETURN_GENERATED_KEYS` + `GeneratedKeyHolder` — no
   `SELECT MAX(id)` race.

## JSON storage

Flexible, variable-shape data is stored as JSON text and (de)serialized
with Jackson:

| Column | JSON shape |
|---|---|
| `request_history.query_params`, `.request_headers` | array of `{key, value, enabled}` |
| `request_history.response_headers` | object `name -> [values]` |
| `request_history.assertion_results` | array of `AssertionResultDto` |
| `saved_requests.headers`, `.query_params`, `.assertions` | arrays of DTOs |
| `saved_requests.request_body` (FORM only) | array of key/value rows |
| `saved_requests.auth_config` | `AuthConfigDto` with secrets stripped |
| `environments.variables` | array of `{name, value, secret}` — secret values always stored as `""` |

Trade-off: JSON columns can't be indexed or queried field-by-field in
SQL, but these shapes are always read/written whole (a record is opened,
an environment is loaded), so nothing is lost. If a column ever needed
SQL-level filtering, it would become real columns.

Parsing is defensive: corrupt/absent JSON degrades to an empty list
instead of a 500 (`HistoryService.parseList`).

## SQLite pragmas and transactions

Configured in `application.properties` / `DatabaseConfig`:

- `PRAGMA foreign_keys=ON` — per connection, set via Hikari's
  `connection-init-sql` so *every* pooled connection enforces the FK
  (required for cascade deletes).
- `PRAGMA journal_mode=WAL` — Write-Ahead Logging: readers don't block
  the single writer, and vice versa. Persistent property of the file.
- `PRAGMA busy_timeout=5000` — a writer waits up to 5 s for the lock
  instead of failing instantly with "database is locked".

Each repository write is a single statement executed by JdbcTemplate,
which runs it in its own transaction (autocommit otherwise). Multi-table
operations don't exist in this app, so there is nothing to make atomic
beyond the statement itself.

## Concurrency limitations (honest list)

- **One writer at a time.** WAL softens this (readers proceed during a
  write) but two writers still serialize. The 20-worker benchmark shows
  the cost: throughput doubled vs. sequential, but average latency rose
  to ~152 ms (see `docs/benchmark-results.md`).
- **The pool is deliberately small** (Hikari max 5 connections). That
  bounds concurrent writers and keeps lock contention manageable for a
  single-user tool.
- **Not a multi-user database.** If API Probe ever needed many users,
  this is the first thing to replace (e.g. PostgreSQL) — see the
  interview guide.

## Testing

Integration tests run against a *separate* temporary database file
(`target/apiprobe-test.db`, Spring Boot test properties override the
datasource URL), so tests never touch the personal database. The test
context still applies `schema.sql` and the pragmas, which is what makes
the cascade-delete test meaningful.
