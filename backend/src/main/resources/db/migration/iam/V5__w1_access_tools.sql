-- Wave 1 (platform): account activity, session tracking, composite roles, identity-provider group mapping, access reviews, more scope types.
-- Additive: no existing column or row changes meaning. Everything here is read only while its switch (iam.session.tracking_enabled, iam.composite_roles.enabled,
-- iam.group_mapping.enabled) is off, except iam.user_activity, which is always kept (a last-sign-in time is not a decision).

-- scope types: any upper-case dimension name, so that cost centre, project, purchasing or sales organisation scopes can be assigned (PLATFORM-003)
ALTER TABLE iam.user_scope DROP CONSTRAINT IF EXISTS user_scope_scope_type_check;
ALTER TABLE iam.user_scope ADD CONSTRAINT user_scope_scope_type_check CHECK (scope_type ~ '^[A-Z][A-Z0-9_]{1,29}$');

CREATE TABLE iam.user_activity (
  user_id        UUID PRIMARY KEY REFERENCES iam.app_user(id) ON DELETE CASCADE,
  last_login_at  TIMESTAMPTZ,
  last_failed_at TIMESTAMPTZ,
  login_count    BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE iam.app_session (
  id           TEXT PRIMARY KEY CHECK (id <> ''),            -- the token id (jti) of the access token
  user_id      UUID NOT NULL REFERENCES iam.app_user(id) ON DELETE CASCADE,
  created_at   TIMESTAMPTZ NOT NULL,
  last_seen_at TIMESTAMPTZ NOT NULL,
  expires_at   TIMESTAMPTZ NOT NULL,
  revoked_at   TIMESTAMPTZ,
  revoked_by   TEXT,
  revoke_reason TEXT
);
CREATE INDEX app_session_user ON iam.app_session (user_id, created_at DESC);
CREATE INDEX app_session_open ON iam.app_session (expires_at) WHERE revoked_at IS NULL;

CREATE TABLE iam.role_include (
  role_code     TEXT NOT NULL REFERENCES iam.role(code) ON DELETE CASCADE,
  included_code TEXT NOT NULL REFERENCES iam.role(code) ON DELETE CASCADE,
  PRIMARY KEY (role_code, included_code),
  CHECK (role_code <> included_code)
);

CREATE TABLE iam.group_role (
  group_name TEXT NOT NULL CHECK (group_name <> ''),
  role_code  TEXT NOT NULL REFERENCES iam.role(code) ON DELETE CASCADE,
  PRIMARY KEY (group_name, role_code)
);

CREATE TABLE iam.recert_campaign (
  id         BIGSERIAL PRIMARY KEY,
  name       TEXT NOT NULL CHECK (name <> ''),
  status     TEXT NOT NULL CHECK (status IN ('OPEN','CLOSED')),
  due_date   DATE,
  created_by TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  closed_by  TEXT,
  closed_at  TIMESTAMPTZ
);

CREATE TABLE iam.recert_item (
  id          BIGSERIAL PRIMARY KEY,
  campaign_id BIGINT NOT NULL REFERENCES iam.recert_campaign(id) ON DELETE CASCADE,
  user_id     UUID NOT NULL REFERENCES iam.app_user(id),
  username    TEXT NOT NULL,
  reviewer    TEXT NOT NULL,                                  -- the login that must decide
  snapshot    TEXT NOT NULL,                                  -- roles and scopes at the start of the campaign (JSON text): the evidence
  decision    TEXT NOT NULL DEFAULT 'PENDING' CHECK (decision IN ('PENDING','CONFIRMED','REVOKED')),
  decided_by  TEXT,
  decided_at  TIMESTAMPTZ,
  comment     TEXT,
  UNIQUE (campaign_id, user_id)
);
CREATE INDEX recert_item_reviewer ON iam.recert_item (reviewer, decision);
