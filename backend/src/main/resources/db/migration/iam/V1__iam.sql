-- Identity & access: users, roles, role->permission (module.object.action), org scopes.
CREATE SCHEMA IF NOT EXISTS iam;

CREATE TABLE iam.app_user (
  id              UUID PRIMARY KEY,
  username        TEXT NOT NULL CHECK (username ~ '^[a-z0-9][a-z0-9._@-]{1,63}$'),
  display_name    TEXT NOT NULL CHECK (display_name <> ''),
  email           TEXT,
  password_hash   TEXT,                                    -- NULL for OIDC users
  auth_source     TEXT NOT NULL CHECK (auth_source IN ('LOCAL','OIDC')),
  active          BOOLEAN NOT NULL DEFAULT TRUE,
  failed_attempts INT NOT NULL DEFAULT 0,
  locked_until    TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL,
  version         INT NOT NULL DEFAULT 0,
  CHECK (auth_source <> 'LOCAL' OR password_hash IS NOT NULL)
);
CREATE UNIQUE INDEX app_user_username_uq ON iam.app_user (username);

CREATE TABLE iam.permission (
  code        TEXT PRIMARY KEY CHECK (code ~ '^[a-z][a-z0-9_]*\.[a-z][a-z0-9_]*\.[a-z][a-z0-9_]*$'),
  module      TEXT NOT NULL,
  description TEXT NOT NULL
);

CREATE TABLE iam.role (
  code        TEXT PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
  name        TEXT NOT NULL CHECK (name <> ''),
  description TEXT NOT NULL DEFAULT '',
  system_role BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE iam.role_permission (
  role_code  TEXT NOT NULL REFERENCES iam.role(code) ON DELETE CASCADE,
  permission TEXT NOT NULL REFERENCES iam.permission(code) ON DELETE CASCADE,
  PRIMARY KEY (role_code, permission)
);

CREATE TABLE iam.user_role (
  user_id   UUID NOT NULL REFERENCES iam.app_user(id) ON DELETE CASCADE,
  role_code TEXT NOT NULL REFERENCES iam.role(code) ON DELETE CASCADE,
  PRIMARY KEY (user_id, role_code)
);

-- scope_value '*' = all units of the type
CREATE TABLE iam.user_scope (
  user_id     UUID NOT NULL REFERENCES iam.app_user(id) ON DELETE CASCADE,
  scope_type  TEXT NOT NULL CHECK (scope_type IN ('COMPANY_CODE','PLANT')),
  scope_value TEXT NOT NULL CHECK (scope_value <> ''),
  PRIMARY KEY (user_id, scope_type, scope_value)
);
