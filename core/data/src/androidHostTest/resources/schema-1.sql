CREATE TABLE account_row (
  layer        INTEGER NOT NULL CHECK (layer IN (0, 1)),
  id           TEXT    NOT NULL,
  workspace_id TEXT    NOT NULL,
  name         TEXT    NOT NULL,
  currency     TEXT    NOT NULL,
  icon         TEXT,
  archived     INTEGER NOT NULL,
  balance      INTEGER,
  touched_at   INTEGER,
  pending      INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (id, layer)
);

CREATE TABLE anchor_row (
  layer          INTEGER NOT NULL CHECK (layer IN (0, 1)),
  id             TEXT    NOT NULL,
  workspace_id   TEXT    NOT NULL,
  account_id     TEXT    NOT NULL,
  value          INTEGER NOT NULL,
  difference     INTEGER,
  occurred_at    INTEGER NOT NULL,
  offset_seconds INTEGER NOT NULL,
  local_day      TEXT    NOT NULL,
  pending        INTEGER NOT NULL DEFAULT 0,
  removed        INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (id, layer)
);

CREATE TABLE balance_effect (
  write_seq  INTEGER NOT NULL,
  account_id TEXT    NOT NULL,
  PRIMARY KEY (write_seq, account_id)
);

CREATE TABLE cached_answer (
  workspace_id TEXT    NOT NULL,
  request      TEXT    NOT NULL,
  body         TEXT    NOT NULL,
  fetched_at   INTEGER NOT NULL,
  PRIMARY KEY (workspace_id, request)
);

CREATE TABLE category_row (
  layer        INTEGER NOT NULL CHECK (layer IN (0, 1)),
  id           TEXT    NOT NULL,
  workspace_id TEXT    NOT NULL,
  parent_id    TEXT,
  name         TEXT    NOT NULL,
  kind         TEXT    NOT NULL,
  system_code  TEXT,
  icon         TEXT,
  archived     INTEGER NOT NULL,
  touched_at   INTEGER,
  pending      INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (id, layer)
);

CREATE TABLE entry_row (
  layer          INTEGER NOT NULL CHECK (layer IN (0, 1)),
  id             TEXT    NOT NULL,
  side           TEXT    NOT NULL CHECK (side IN ('NONE', 'SOURCE', 'TARGET')),
  workspace_id   TEXT    NOT NULL,
  account_id     TEXT    NOT NULL,
  kind           TEXT    NOT NULL,
  category_id    TEXT,
  amount         INTEGER NOT NULL,
  occurred_at    INTEGER NOT NULL,
  offset_seconds INTEGER NOT NULL,
  local_day      TEXT    NOT NULL,
  comment        TEXT,
  rate           TEXT,
  pending        INTEGER NOT NULL DEFAULT 0,
  removed        INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (id, layer, side),
  CHECK ((side = 'NONE') = (category_id IS NOT NULL) OR removed = 1)
);

CREATE TABLE owner (
  only_row          INTEGER NOT NULL PRIMARY KEY CHECK (only_row = 1),
  user_id           TEXT    NOT NULL,
  open_workspace_id TEXT
);

CREATE TABLE queued_write (
  seq          INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
  workspace_id TEXT    NOT NULL,
  type         TEXT    NOT NULL,
  entity_id    TEXT    NOT NULL,
  format       INTEGER NOT NULL,
  payload      TEXT    NOT NULL,
  made_at      INTEGER NOT NULL,
  state        TEXT    NOT NULL CHECK (state IN ('WAITING', 'ATTEMPTED', 'LANDED', 'REFUSED')),
  refusal      TEXT
);

CREATE TABLE workspace (
  id                TEXT    NOT NULL PRIMARY KEY,
  position          INTEGER NOT NULL,
  name              TEXT    NOT NULL,
  status            TEXT    NOT NULL,
  default_currency  TEXT    NOT NULL,
  version           INTEGER NOT NULL,
  touched_at        TEXT,
  pulled_version    INTEGER,
  pulled_touched_at TEXT,
  balances_day      TEXT,
  pulled_at         INTEGER,
  gone              INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_account_row_workspace ON account_row (workspace_id, layer);

CREATE INDEX idx_anchor_row_account ON anchor_row (account_id, occurred_at, id);

CREATE INDEX idx_anchor_row_workspace ON anchor_row (workspace_id, layer);

CREATE INDEX idx_balance_effect_account ON balance_effect (account_id);

CREATE INDEX idx_category_row_workspace ON category_row (workspace_id, layer);

CREATE INDEX idx_entry_row_account ON entry_row (account_id, occurred_at, id);

CREATE INDEX idx_entry_row_workspace ON entry_row (workspace_id, occurred_at, id);

CREATE INDEX idx_queued_write_entity ON queued_write (entity_id);

CREATE VIEW account AS
SELECT r.* FROM account_row r
WHERE r.layer = 1 OR NOT EXISTS (SELECT 1 FROM account_row l WHERE l.id = r.id AND l.layer = 1);

CREATE VIEW anchor AS
SELECT r.* FROM anchor_row r
WHERE r.removed = 0
  AND (r.layer = 1 OR NOT EXISTS (SELECT 1 FROM anchor_row l WHERE l.id = r.id AND l.layer = 1));

CREATE VIEW category AS
SELECT r.* FROM category_row r
WHERE r.layer = 1 OR NOT EXISTS (SELECT 1 FROM category_row l WHERE l.id = r.id AND l.layer = 1);

CREATE VIEW entry AS
SELECT r.* FROM entry_row r
WHERE r.removed = 0
  AND (r.layer = 1 OR NOT EXISTS (SELECT 1 FROM entry_row l WHERE l.id = r.id AND l.layer = 1));
