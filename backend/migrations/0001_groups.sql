PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS buddies (
  handle TEXT PRIMARY KEY,
  secret_hash TEXT NOT NULL,
  nickname TEXT NOT NULL,
  supporter INTEGER NOT NULL DEFAULT 0,
  theme_id TEXT NOT NULL DEFAULT 'default_cat',
  date TEXT,
  status TEXT,
  streak INTEGER NOT NULL DEFAULT 0,
  status_updated_at TEXT,
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS groups (
  group_id TEXT PRIMARY KEY,
  owner_handle TEXT NOT NULL REFERENCES buddies(handle) ON DELETE CASCADE,
  name TEXT NOT NULL,
  seat_limit INTEGER NOT NULL,
  created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_groups_owner ON groups(owner_handle);

CREATE TABLE IF NOT EXISTS group_members (
  group_id TEXT NOT NULL REFERENCES groups(group_id) ON DELETE CASCADE ON UPDATE CASCADE,
  handle TEXT NOT NULL REFERENCES buddies(handle) ON DELETE CASCADE,
  joined_at TEXT NOT NULL,
  PRIMARY KEY (group_id, handle)
);

CREATE INDEX IF NOT EXISTS idx_group_members_handle ON group_members(handle);
