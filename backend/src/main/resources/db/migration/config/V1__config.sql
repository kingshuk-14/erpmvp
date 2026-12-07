-- Versioned configuration: every value is DRAFT -> ACTIVE -> SUPERSEDED, with who/when. Never updated in place.
CREATE SCHEMA IF NOT EXISTS config;

CREATE TABLE config.config_item (
  key          TEXT NOT NULL CHECK (key ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$'),
  scope        TEXT NOT NULL DEFAULT '*',
  version      INT  NOT NULL CHECK (version >= 1),
  status       TEXT NOT NULL CHECK (status IN ('DRAFT','ACTIVE','SUPERSEDED','DISCARDED')),
  value        JSONB NOT NULL,
  comment      TEXT NOT NULL DEFAULT '',
  created_by   TEXT NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL,
  activated_by TEXT,
  activated_at TIMESTAMPTZ,
  PRIMARY KEY (key, scope, version),
  CHECK ((status IN ('ACTIVE','SUPERSEDED')) = (activated_at IS NOT NULL))
);
CREATE UNIQUE INDEX config_one_active ON config.config_item (key, scope) WHERE status = 'ACTIVE';
CREATE UNIQUE INDEX config_one_draft  ON config.config_item (key, scope) WHERE status = 'DRAFT';

-- value and identity of a version are immutable; only the status may move forward.
CREATE FUNCTION config.guard_item() RETURNS trigger AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'config_item rows are never deleted (discard the draft instead)';
  END IF;
  IF NEW.key <> OLD.key OR NEW.scope <> OLD.scope OR NEW.version <> OLD.version
     OR NEW.value <> OLD.value OR NEW.created_by <> OLD.created_by OR NEW.created_at <> OLD.created_at THEN
    RAISE EXCEPTION 'config_item identity and value are immutable; create a new version';
  END IF;
  IF OLD.status IN ('SUPERSEDED','DISCARDED') AND NEW.status <> OLD.status THEN
    RAISE EXCEPTION 'config_item status % is final', OLD.status;
  END IF;
  IF OLD.status = 'ACTIVE' AND NEW.status NOT IN ('ACTIVE','SUPERSEDED') THEN
    RAISE EXCEPTION 'An ACTIVE config_item can only be superseded';
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER config_item_guard BEFORE UPDATE OR DELETE ON config.config_item
  FOR EACH ROW EXECUTE FUNCTION config.guard_item();
