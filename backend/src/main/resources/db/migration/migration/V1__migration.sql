-- Data-migration framework (pilot enablement): staged CSV import batches, their rows, and the idempotency keys of committed rows.
-- Row values are the mapped CSV cells; nothing here is business data of another module (importers write through the owning module).
CREATE SCHEMA IF NOT EXISTS migration;

CREATE TABLE migration.import_batch (
  id             BIGSERIAL PRIMARY KEY,
  importer       TEXT NOT NULL CHECK (importer ~ '^[A-Z][A-Z0-9_]{1,39}$'),
  label          TEXT NOT NULL DEFAULT '',
  status         TEXT NOT NULL CHECK (status IN ('STAGED','READY','COMMITTING','COMMITTED','PARTIAL','ROLLED_BACK','DISCARDED')),
  file_name      TEXT NOT NULL DEFAULT '',
  mapping        JSONB NOT NULL DEFAULT '{}'::jsonb,
  commit_mode    TEXT NOT NULL DEFAULT '' CHECK (commit_mode IN ('','ALL','CHUNK')),
  chunk_size     INTEGER NOT NULL DEFAULT 0,
  on_existing    TEXT NOT NULL DEFAULT 'SKIP' CHECK (on_existing IN ('SKIP','ERROR')),
  total_rows     INTEGER NOT NULL DEFAULT 0,
  valid_rows     INTEGER NOT NULL DEFAULT 0,
  invalid_rows   INTEGER NOT NULL DEFAULT 0,
  duplicate_rows INTEGER NOT NULL DEFAULT 0,
  committed_rows INTEGER NOT NULL DEFAULT 0,
  failed_rows    INTEGER NOT NULL DEFAULT 0,
  last_error     TEXT,
  demo           BOOLEAN NOT NULL DEFAULT FALSE,
  created_by     TEXT NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL,
  validated_at   TIMESTAMPTZ,
  committed_by   TEXT,
  committed_at   TIMESTAMPTZ,
  rolled_back_by TEXT,
  rolled_back_at TIMESTAMPTZ
);
CREATE INDEX import_batch_importer_idx ON migration.import_batch (importer, id DESC);

CREATE TABLE migration.import_row (
  batch_id BIGINT NOT NULL REFERENCES migration.import_batch(id) ON DELETE CASCADE,
  row_no   INTEGER NOT NULL CHECK (row_no >= 1),
  status   TEXT NOT NULL CHECK (status IN ('VALID','INVALID','DUPLICATE','COMMITTED','FAILED','ROLLED_BACK')),
  key      TEXT NOT NULL DEFAULT '',
  "values" JSONB NOT NULL,
  errors   JSONB NOT NULL DEFAULT '[]'::jsonb,
  warnings JSONB NOT NULL DEFAULT '[]'::jsonb,
  ref      TEXT,
  PRIMARY KEY (batch_id, row_no)
);
CREATE INDEX import_row_status_idx ON migration.import_row (batch_id, status);

-- One row per committed key: the idempotency guard (a key is imported once) and the legacy-key to new-number mapping.
CREATE TABLE migration.import_key (
  importer   TEXT NOT NULL,
  key        TEXT NOT NULL CHECK (key <> ''),
  batch_id   BIGINT NOT NULL REFERENCES migration.import_batch(id),
  row_no     INTEGER NOT NULL,
  ref        TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  PRIMARY KEY (importer, key)
);
CREATE INDEX import_key_batch_idx ON migration.import_key (batch_id);
