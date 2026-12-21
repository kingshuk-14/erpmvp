-- Per-user settings (PLATFORM-083/085/086 preferences, PLATFORM-100 saved list views, PLATFORM-103 dashboard layouts). Additive. A shared row is visible to everybody (published by a person who holds iam.setting.publish).
CREATE TABLE iam.user_setting (
  id         BIGSERIAL PRIMARY KEY,
  user_id    UUID NOT NULL REFERENCES iam.app_user(id) ON DELETE CASCADE,
  kind       TEXT NOT NULL CHECK (kind IN ('PREFERENCES', 'VIEW', 'LAYOUT')),
  name       TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
  data       JSONB NOT NULL,
  shared     BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at TIMESTAMPTZ NOT NULL,
  UNIQUE (user_id, kind, name)
);
CREATE INDEX user_setting_shared ON iam.user_setting (kind) WHERE shared;
