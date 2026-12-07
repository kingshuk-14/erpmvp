-- Platform audit trail: append-only business events (who / what / when / before / after).
-- The financial hash chain stays in the fi schema; this is the cross-module trail.
CREATE SCHEMA IF NOT EXISTS audit;

CREATE TABLE audit.event (
  id           BIGSERIAL PRIMARY KEY,
  at           TIMESTAMPTZ NOT NULL,
  actor        TEXT NOT NULL CHECK (actor <> ''),
  module       TEXT NOT NULL CHECK (module <> ''),
  action       TEXT NOT NULL CHECK (action <> ''),
  object_type  TEXT,
  object_id    TEXT,
  before_state JSONB,
  after_state  JSONB,
  detail       TEXT
);
CREATE INDEX event_module_idx ON audit.event (module, id DESC);
CREATE INDEX event_object_idx ON audit.event (object_type, object_id);

CREATE FUNCTION audit.forbid_change() RETURNS trigger AS $$
BEGIN
  RAISE EXCEPTION 'audit.event is append-only and immutable (% attempted)', TG_OP;
END $$ LANGUAGE plpgsql;

CREATE TRIGGER event_immutable BEFORE UPDATE OR DELETE ON audit.event
  FOR EACH ROW EXECUTE FUNCTION audit.forbid_change();
CREATE TRIGGER event_no_truncate BEFORE TRUNCATE ON audit.event
  FOR EACH STATEMENT EXECUTE FUNCTION audit.forbid_change();
