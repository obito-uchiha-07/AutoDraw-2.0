PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS installations (
  installation_id TEXT PRIMARY KEY,
  created_at TEXT NOT NULL,
  last_seen TEXT NOT NULL,
  app_version TEXT NOT NULL DEFAULT '',
  android_version TEXT NOT NULL DEFAULT '',
  device_model TEXT NOT NULL DEFAULT '',
  telemetry_consent INTEGER NOT NULL DEFAULT 0,
  blocked INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_installations_last_seen ON installations(last_seen);
CREATE INDEX IF NOT EXISTS idx_installations_blocked ON installations(blocked);

CREATE TABLE IF NOT EXISTS activity_events (
  event_id INTEGER PRIMARY KEY AUTOINCREMENT,
  installation_id TEXT NOT NULL,
  event_type TEXT NOT NULL,
  created_at TEXT NOT NULL,
  app_version TEXT NOT NULL DEFAULT '',
  detail TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_events_created_at ON activity_events(created_at);
CREATE INDEX IF NOT EXISTS idx_events_installation ON activity_events(installation_id, created_at);

CREATE TABLE IF NOT EXISTS service_state (
  state_key TEXT PRIMARY KEY,
  state_value TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
INSERT OR IGNORE INTO service_state(state_key,state_value,updated_at)
VALUES('maintenance_mode','false',datetime('now'));

CREATE TABLE IF NOT EXISTS owner_login_attempts (
  attempt_id INTEGER PRIMARY KEY AUTOINCREMENT,
  attempted_at TEXT NOT NULL,
  success INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_owner_attempts_time ON owner_login_attempts(attempted_at);
