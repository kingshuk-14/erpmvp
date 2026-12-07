-- FI-004 fixed assets and later FI documents use the generic record store (platform.records): kinds ASSET and DEPRUN.
CREATE TABLE fi.record (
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
CREATE INDEX record_scope ON fi.record (kind, company_code, status);
CREATE INDEX record_partner ON fi.record (kind, partner_id);
CREATE INDEX record_doc_date ON fi.record (kind, doc_date);

INSERT INTO fi.posting_event (code, description) VALUES
 ('ASSET_ACQUISITION',          'Capitalise a fixed asset (asset cost vs asset acquisition clearing)'),
 ('ASSET_DISPOSAL',             'Retire a fixed asset (cost and accumulated depreciation removed; proceeds, gain or loss)'),
 ('ASSET_REVALUATION',          'Revalue a fixed asset (cost vs revaluation reserve or loss) - provisional accounting policy');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('ASSET_ACQUISITION',1,'D','ASSET_COST','AMOUNT',NULL,false), ('ASSET_ACQUISITION',2,'C','ASSET_CLEARING','AMOUNT',NULL,false),
 ('ASSET_DISPOSAL',1,'D','ACCUMULATED_DEPRECIATION','ACCUM',NULL,true), ('ASSET_DISPOSAL',2,'D','DISPOSAL_CLEARING','PROCEEDS',NULL,true),
 ('ASSET_DISPOSAL',3,'D','DISPOSAL_LOSS','LOSS',NULL,true), ('ASSET_DISPOSAL',4,'C','ASSET_COST','COST',NULL,false),
 ('ASSET_DISPOSAL',5,'C','DISPOSAL_GAIN','GAIN',NULL,true),
 ('ASSET_REVALUATION',1,'D','ASSET_COST','INCREASE',NULL,true), ('ASSET_REVALUATION',2,'C','REVALUATION_RESERVE','INCREASE',NULL,true),
 ('ASSET_REVALUATION',3,'D','REVALUATION_LOSS','DECREASE',NULL,true), ('ASSET_REVALUATION',4,'C','ASSET_COST','DECREASE',NULL,true);
