-- Gen AI provider registry (A-10). Lives in the config module's migration set; objects are in schema "ai".
-- DEFAULT-DENY: a provider row is created disabled with no data classes; nothing leaves the network until an administrator enables it.
-- Credentials are NEVER stored: credential_ref only names environment variables ("env:NAME[,env:NAME2]").
CREATE SCHEMA IF NOT EXISTS ai;

CREATE TABLE ai.provider (
  id                TEXT PRIMARY KEY CHECK (id ~ '^[a-z][a-z0-9_-]{1,39}$'),
  kind              TEXT NOT NULL CHECK (kind IN ('OPENAI_COMPATIBLE','AZURE_OPENAI','ANTHROPIC','AWS_BEDROCK','GOOGLE_VERTEX')),
  enabled           BOOLEAN NOT NULL DEFAULT FALSE,
  endpoint          TEXT,
  model             TEXT NOT NULL CHECK (model <> ''),
  credential_ref    TEXT NOT NULL DEFAULT '' CHECK (credential_ref ~ '^(env:[A-Z][A-Z0-9_]*(,env:[A-Z][A-Z0-9_]*)*)?$'),
  data_classes      TEXT NOT NULL DEFAULT '',
  region            TEXT,
  project           TEXT,
  api_version       TEXT,
  timeout_seconds   INT NOT NULL DEFAULT 30 CHECK (timeout_seconds BETWEEN 1 AND 300),
  max_retries       INT NOT NULL DEFAULT 2 CHECK (max_retries BETWEEN 0 AND 5),
  calls_per_minute  INT NOT NULL DEFAULT 30 CHECK (calls_per_minute > 0),
  tokens_per_day    BIGINT NOT NULL DEFAULT 200000 CHECK (tokens_per_day > 0)
);

CREATE TABLE ai.route (
  use_case    TEXT PRIMARY KEY CHECK (use_case ~ '^[a-z][a-z0-9_.-]{1,39}$'),
  provider_id TEXT NOT NULL REFERENCES ai.provider(id)
);

CREATE TABLE ai.setting (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL
);

CREATE TABLE ai.usage (
  id          BIGSERIAL PRIMARY KEY,
  at          TIMESTAMPTZ NOT NULL,
  provider_id TEXT NOT NULL,
  use_case    TEXT NOT NULL,
  username    TEXT NOT NULL,
  status      TEXT NOT NULL,
  tokens_in   BIGINT NOT NULL DEFAULT 0,
  tokens_out  BIGINT NOT NULL DEFAULT 0,
  millis      BIGINT NOT NULL DEFAULT 0,
  redactions  INT NOT NULL DEFAULT 0,
  detail      TEXT
);
CREATE INDEX usage_provider_at ON ai.usage (provider_id, at);
