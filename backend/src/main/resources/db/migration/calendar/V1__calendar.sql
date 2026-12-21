-- Calendar: shared calendars and their holidays (reference kinds CALENDAR, CAL_DAY).
-- Generic document / reference record store (see platform.records): header columns for lists, scoping and reports; everything else in jsonb.
-- Money is stored as integer minor units (in "amount" and inside "data"); there are no floating-point numbers.
CREATE SCHEMA IF NOT EXISTS calendar;
CREATE TABLE calendar.record (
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
CREATE INDEX record_scope ON calendar.record (kind, company_code, status);
CREATE INDEX record_partner ON calendar.record (kind, partner_id);
CREATE INDEX record_doc_date ON calendar.record (kind, doc_date);
