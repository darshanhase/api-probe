-- =============================================================
-- API Probe database schema (SQLite)
-- Four tables, created idempotently on every application start.
-- All timestamps are UTC ISO-8601 strings, e.g. 2026-01-01T10:00:00Z
-- =============================================================

-- -------------------------------------------------------------
-- 1) History of every executed request (successful or failed).
--    response_* columns are nullable: a network failure means no
--    HTTP response was ever received.
--    request_body / response_body are nullable: payloads are only
--    stored when the user explicitly enables storePayloads.
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS request_history (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    method              TEXT    NOT NULL,
    url                 TEXT    NOT NULL,
    query_params        TEXT,               -- JSON array of key/value/enabled
    request_headers     TEXT,               -- JSON array, sensitive values redacted
    body_type           TEXT,
    request_body        TEXT,               -- nullable (payload storage disabled)
    response_status     INTEGER,            -- nullable (no response received)
    response_headers    TEXT,               -- JSON object, nullable
    response_body       TEXT,               -- nullable (payload storage disabled)
    response_time_ms    INTEGER,
    response_size_bytes INTEGER,
    assertion_results   TEXT,               -- JSON array of assertion outcomes
    error_message       TEXT,               -- set when the execution failed
    executed_at         TEXT    NOT NULL    -- UTC ISO-8601
);

-- Indexes on the fields used by history search / filter / sort.
CREATE INDEX IF NOT EXISTS idx_history_executed_at ON request_history(executed_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_history_method      ON request_history(method);
CREATE INDEX IF NOT EXISTS idx_history_status      ON request_history(response_status);

-- -------------------------------------------------------------
-- 2) Collections of reusable requests (one-to-many with saved_requests).
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS collections (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT NOT NULL,
    description TEXT,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL
);

-- -------------------------------------------------------------
-- 3) Requests saved inside a collection.
--    Foreign key with ON DELETE CASCADE: deleting a collection
--    removes all of its saved requests (requires PRAGMA foreign_keys=ON).
--    auth_config only ever contains non-secret settings/placeholders.
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS saved_requests (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    collection_id  INTEGER NOT NULL,
    name           TEXT NOT NULL,
    method         TEXT,
    url            TEXT,
    headers        TEXT,               -- JSON array
    query_params   TEXT,               -- JSON array
    body_type      TEXT,
    request_body   TEXT,
    auth_config    TEXT,               -- JSON, no secret values
    assertions     TEXT,               -- JSON array
    created_at     TEXT NOT NULL,
    updated_at     TEXT NOT NULL,
    FOREIGN KEY (collection_id) REFERENCES collections(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_saved_requests_collection ON saved_requests(collection_id);

-- -------------------------------------------------------------
-- 4) Environments holding {{variable}} definitions.
--    variables is a JSON array of {name, value, secret}.
--    Secret entries are stored with an empty value: their real
--    value only exists in memory while a request is executing.
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS environments (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT NOT NULL,
    variables   TEXT,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL
);
