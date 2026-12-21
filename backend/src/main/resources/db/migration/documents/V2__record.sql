-- Document store (PLATFORM-096) and file attachments: folders, documents and versions are generic records of this schema (kinds DMS_FOLDER, DMS_DOC, DMS_VERSION).
-- File content is NOT stored here: it is in the object store, addressed by its SHA-256 (platform.documents BlobStore); the version record keeps the hash.
CREATE TABLE documents.record (
  id           BIGSERIAL PRIMARY KEY,
  kind         TEXT        NOT NULL CHECK (kind ~ '^[A-Za-z][A-Za-z0-9_.]{0,59}$'),
  number       TEXT        NOT NULL CHECK (number <> ''),
  company_code TEXT,
  status       TEXT        NOT NULL CHECK (status <> ''),
  partner_id   TEXT,
  doc_date     DATE,
  currency     TEXT,
  amount       BIGINT      NOT NULL DEFAULT 0,
  data         JSONB       NOT NULL DEFAULT '{}'::jsonb,
  version      BIGINT      NOT NULL DEFAULT 0,
  created_by   TEXT        NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL,
  updated_by   TEXT        NOT NULL,
  updated_at   TIMESTAMPTZ NOT NULL,
  CONSTRAINT record_key UNIQUE (kind, number)
);
CREATE INDEX record_scope ON documents.record (kind, company_code, status);
CREATE INDEX record_partner ON documents.record (kind, partner_id);
CREATE INDEX record_doc_date ON documents.record (kind, doc_date);
CREATE INDEX record_dms_ref ON documents.record ((data ->> 'ref')) WHERE kind = 'DMS_DOC';
CREATE INDEX record_dms_folder ON documents.record ((data ->> 'folder')) WHERE kind = 'DMS_DOC';
CREATE INDEX record_dms_doc ON documents.record ((data ->> 'doc')) WHERE kind = 'DMS_VERSION';
