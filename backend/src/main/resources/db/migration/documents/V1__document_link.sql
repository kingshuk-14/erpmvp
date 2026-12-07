-- Document-flow graph (ARCHITECTURE section 3.4): which document followed which (Order -> Delivery -> Billing -> FI doc -> Payment).
-- Documents are identified by (type, id) strings owned by the module that issues them; this module never joins to their tables.
-- Links are history: append-only (reversals and clearings add links, nothing is edited or removed).
CREATE SCHEMA IF NOT EXISTS documents;

CREATE TABLE documents.document_link (
  id           BIGSERIAL PRIMARY KEY,
  source_type  TEXT NOT NULL CHECK (source_type ~ '^[A-Z][A-Z0-9_]{1,31}$'),
  source_id    TEXT NOT NULL CHECK (source_id <> ''),
  target_type  TEXT NOT NULL CHECK (target_type ~ '^[A-Z][A-Z0-9_]{1,31}$'),
  target_id    TEXT NOT NULL CHECK (target_id <> ''),
  kind         TEXT NOT NULL CHECK (kind IN ('FOLLOW_ON','REVERSAL','CLEARING','REFERENCE')),
  company_code TEXT,                                   -- NULL = not company specific; used to scope the flow viewer
  created_at   TIMESTAMPTZ NOT NULL,
  created_by   TEXT NOT NULL,
  CONSTRAINT no_self_link CHECK (NOT (source_type = target_type AND source_id = target_id)),
  CONSTRAINT document_link_unique UNIQUE (source_type, source_id, target_type, target_id, kind)
);
CREATE INDEX document_link_source_idx ON documents.document_link (source_type, source_id);
CREATE INDEX document_link_target_idx ON documents.document_link (target_type, target_id);

CREATE FUNCTION documents.forbid_change() RETURNS trigger AS $$
BEGIN RAISE EXCEPTION 'Document links are append-only'; END $$ LANGUAGE plpgsql SET search_path = documents, pg_catalog;
CREATE TRIGGER document_link_immutable BEFORE UPDATE OR DELETE ON documents.document_link
  FOR EACH ROW EXECUTE FUNCTION documents.forbid_change();
CREATE TRIGGER document_link_no_truncate BEFORE TRUNCATE ON documents.document_link
  FOR EACH STATEMENT EXECUTE FUNCTION documents.forbid_change();
