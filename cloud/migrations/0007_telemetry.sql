CREATE TABLE IF NOT EXISTS telemetry_usage (
 account TEXT NOT NULL REFERENCES accounts(id),
 day TEXT NOT NULL,
 event TEXT NOT NULL,
 platform TEXT NOT NULL DEFAULT 'android',
 version TEXT NOT NULL DEFAULT '',
 count INTEGER NOT NULL DEFAULT 0,
 updated_at INTEGER NOT NULL,
 PRIMARY KEY(account, day, event, platform)
);
CREATE TABLE IF NOT EXISTS telemetry_errors (
 id INTEGER PRIMARY KEY AUTOINCREMENT,
 account TEXT NOT NULL REFERENCES accounts(id),
 ts INTEGER NOT NULL,
 kind TEXT NOT NULL,
 detail TEXT NOT NULL DEFAULT '',
 version TEXT NOT NULL DEFAULT '',
 platform TEXT NOT NULL DEFAULT 'android'
);
CREATE INDEX IF NOT EXISTS idx_telemetry_errors_account_ts ON telemetry_errors(account, ts DESC);
