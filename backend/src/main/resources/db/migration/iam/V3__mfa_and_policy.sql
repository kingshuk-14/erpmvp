-- IAM: MFA (TOTP, RFC 6238), recovery codes, password history and the security policy (A-09).
-- The TOTP secret is stored ENCRYPTED (AES-256-GCM, key from the environment); recovery codes only as SHA-256 hashes.
CREATE TABLE iam.security_policy (
  key        TEXT PRIMARY KEY CHECK (key ~ '^[a-z][a-z0-9_.]*$'),
  value      TEXT NOT NULL,
  updated_by TEXT NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE iam.user_mfa (
  user_id     UUID PRIMARY KEY REFERENCES iam.app_user(id),
  secret_enc  TEXT NOT NULL,
  confirmed   BOOLEAN NOT NULL DEFAULT FALSE,
  last_step   BIGINT NOT NULL DEFAULT 0,           -- last accepted 30 s time step: a code can be used once
  enrolled_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE iam.mfa_recovery_code (
  user_id   UUID NOT NULL REFERENCES iam.app_user(id),
  code_hash TEXT NOT NULL,
  used_at   TIMESTAMPTZ,
  PRIMARY KEY (user_id, code_hash)
);

CREATE TABLE iam.password_history (
  id            BIGSERIAL PRIMARY KEY,
  user_id       UUID NOT NULL REFERENCES iam.app_user(id),
  password_hash TEXT NOT NULL,
  changed_at    TIMESTAMPTZ NOT NULL
);
CREATE INDEX password_history_user ON iam.password_history (user_id, id DESC);
