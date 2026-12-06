-- TQD KidGuard v3.0 — Cloudflare D1 Schema

CREATE TABLE IF NOT EXISTS users (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  username TEXT NOT NULL UNIQUE COLLATE NOCASE,
  password_hash TEXT NOT NULL,
  display_name TEXT NOT NULL DEFAULT 'Bố Mẹ',
  avatar TEXT NOT NULL DEFAULT '',
  default_pin TEXT NOT NULL DEFAULT '1601',
  email TEXT NOT NULL DEFAULT '',
  phone TEXT NOT NULL DEFAULT '',
  role TEXT NOT NULL DEFAULT 'user',
  plan_status TEXT NOT NULL DEFAULT 'trial',
  trial_started_at INTEGER NOT NULL DEFAULT 0,
  trial_ends_at INTEGER NOT NULL DEFAULT 0,
  license_expires_at INTEGER NOT NULL DEFAULT 0,
  active_license_key TEXT NOT NULL DEFAULT '',
  telegram_bot_token TEXT NOT NULL DEFAULT '',
  telegram_chat_id TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS sessions (
  token TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS devices (
  device_id TEXT PRIMARY KEY,
  pairing_code TEXT NOT NULL UNIQUE,
  owner_user_id INTEGER,
  device_name TEXT NOT NULL,
  child_name TEXT NOT NULL DEFAULT '',
  child_avatar TEXT NOT NULL DEFAULT '',
  device_type TEXT NOT NULL DEFAULT 'tablet',
  app_flavor TEXT NOT NULL DEFAULT 'guard',
  model TEXT NOT NULL DEFAULT '',
  pin_code TEXT NOT NULL DEFAULT '1601',
  device_token TEXT NOT NULL DEFAULT '',
  battery_level INTEGER NOT NULL DEFAULT -1,
  is_locked INTEGER NOT NULL DEFAULT 0,
  daily_limit_min INTEGER NOT NULL DEFAULT 120,
  used_today_min INTEGER NOT NULL DEFAULT 0,
  policy_json TEXT NOT NULL DEFAULT '{}',
  runtime_json TEXT NOT NULL DEFAULT '{}',
  last_seen_at INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS license_keys (
  license_key TEXT PRIMARY KEY,
  plan_type TEXT NOT NULL DEFAULT '30d',
  duration_days INTEGER NOT NULL DEFAULT 30,
  max_devices INTEGER NOT NULL DEFAULT 5,
  status TEXT NOT NULL DEFAULT 'unused',
  used_by_user_id INTEGER,
  used_at INTEGER NOT NULL DEFAULT 0,
  created_by TEXT NOT NULL DEFAULT 'admin',
  note TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS access_requests (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL,
  owner_user_id INTEGER NOT NULL,
  request_type TEXT NOT NULL DEFAULT 'more_time',
  package_name TEXT NOT NULL DEFAULT '',
  app_label TEXT NOT NULL DEFAULT '',
  requested_minutes INTEGER NOT NULL DEFAULT 15,
  reason TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL DEFAULT 'pending',
  granted_minutes INTEGER NOT NULL DEFAULT 0,
  parent_note TEXT NOT NULL DEFAULT '',
  attempt_count INTEGER NOT NULL DEFAULT 1,
  last_attempt_at INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  resolved_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS device_commands (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL,
  command_type TEXT NOT NULL,
  payload_json TEXT NOT NULL DEFAULT '{}',
  status TEXT NOT NULL DEFAULT 'pending',
  created_at INTEGER NOT NULL,
  delivered_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS usage_daily (
  device_id TEXT NOT NULL,
  day_key TEXT NOT NULL,
  package_name TEXT NOT NULL,
  app_label TEXT NOT NULL DEFAULT '',
  minutes INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (device_id, day_key, package_name)
);

CREATE TABLE IF NOT EXISTS rewards (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  owner_user_id INTEGER NOT NULL,
  device_id TEXT NOT NULL,
  title TEXT NOT NULL,
  bonus_minutes INTEGER NOT NULL DEFAULT 15,
  status TEXT NOT NULL DEFAULT 'open',
  created_at INTEGER NOT NULL,
  completed_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS proof_submissions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL,
  owner_user_id INTEGER NOT NULL,
  reward_id INTEGER NOT NULL DEFAULT 0,
  title TEXT NOT NULL DEFAULT '',
  note TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL DEFAULT 'pending',
  granted_minutes INTEGER NOT NULL DEFAULT 0,
  parent_note TEXT NOT NULL DEFAULT '',
  mime_type TEXT NOT NULL DEFAULT 'image/jpeg',
  size_bytes INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  resolved_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS proof_blobs (
  proof_id INTEGER PRIMARY KEY,
  mime_type TEXT NOT NULL DEFAULT 'image/jpeg',
  photo_base64 TEXT NOT NULL,
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS quiz_attempts (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL,
  owner_user_id INTEGER NOT NULL,
  day_key TEXT NOT NULL,
  subject TEXT NOT NULL DEFAULT 'math',
  grade INTEGER NOT NULL DEFAULT 3,
  total_questions INTEGER NOT NULL DEFAULT 5,
  correct_count INTEGER NOT NULL DEFAULT 0,
  passed INTEGER NOT NULL DEFAULT 0,
  bonus_minutes INTEGER NOT NULL DEFAULT 0,
  stars_earned INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_devices_owner ON devices(owner_user_id);
CREATE INDEX IF NOT EXISTS idx_devices_pairing ON devices(pairing_code);
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_requests_owner_status ON access_requests(owner_user_id, status, created_at);
CREATE INDEX IF NOT EXISTS idx_requests_dev ON access_requests(device_id, created_at);
CREATE INDEX IF NOT EXISTS idx_commands_dev_status ON device_commands(device_id, status, id);
CREATE INDEX IF NOT EXISTS idx_usage_dev_day ON usage_daily(device_id, day_key);
CREATE INDEX IF NOT EXISTS idx_rewards_owner ON rewards(owner_user_id, device_id);
CREATE INDEX IF NOT EXISTS idx_proofs_owner_status ON proof_submissions(owner_user_id, status, created_at);
CREATE INDEX IF NOT EXISTS idx_proofs_dev ON proof_submissions(device_id, created_at);
CREATE INDEX IF NOT EXISTS idx_proof_blobs_created ON proof_blobs(created_at);
CREATE INDEX IF NOT EXISTS idx_quiz_dev_day ON quiz_attempts(device_id, day_key, created_at);
