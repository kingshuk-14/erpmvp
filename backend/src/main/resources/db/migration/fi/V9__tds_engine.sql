-- TDS engine and TDS receivable (Wave 8, WP-02). ADDITIVE ONLY: new events, one new table, CHECK constraints on new record kinds and an index. Nothing is dropped, renamed or rewritten.
-- This migration ships NO data: no rate, threshold, section reference, nature code or form number. The signed rate table (kind ref.TDSCODE) is loaded by the customer from a file their
-- chartered accountant has signed (docs/wave8, ops/seed/tds). TDSCODE, TDSPARTY, TDSCERT, TDSENTRY, TDSWRITEOFF, TDSEXC and TDS26AS are generic records in fi.record like the tax structure of V8
-- (specification Appendix D lists them as tables; see docs/DECISIONS.md); only the threshold counter needs a table of its own because it is locked per row.
-- Rollback: set fi.tds.enabled=false (default). The additive objects can stay.

INSERT INTO fi.posting_event (code, description) VALUES
 ('TDS_RECEIVABLE_BOOK',        'TDS deducted by a customer from a receipt (TDS receivable vs customer receivable)'),
 ('TDS_RECEIVABLE_WRITEOFF',    'Explicit write-off of a TDS receivable that was never credited (write-off expense vs TDS receivable)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('TDS_RECEIVABLE_BOOK',1,'D','TDS_RECEIVABLE','AMOUNT',NULL,false), ('TDS_RECEIVABLE_BOOK',2,'C','AR_RECON','AMOUNT','AR',false),
 ('TDS_RECEIVABLE_WRITEOFF',1,'D','TDS_WRITEOFF_EXPENSE','AMOUNT',NULL,false), ('TDS_RECEIVABLE_WRITEOFF',2,'C','TDS_RECEIVABLE','AMOUNT',NULL,false);

-- The threshold counter: payments, deductions and certificate-covered base per (company, party, direction, code, tax year). Rows are created on first use and LOCKED with SELECT ... FOR UPDATE
-- by the TDS engine inside the posting transaction, so concurrent receipts of one party serialise and neither double-deducts nor misses the threshold.
CREATE TABLE fi.tds_position (
  company_code       TEXT   NOT NULL REFERENCES fi.company(company_code),
  party              TEXT   NOT NULL CHECK (party <> ''),
  direction          TEXT   NOT NULL CHECK (direction IN ('RECEIVABLE','PAYABLE')),
  tds_code           TEXT   NOT NULL CHECK (tds_code <> ''),
  tax_year           TEXT   NOT NULL CHECK (tax_year <> ''),
  ytd_base_minor     BIGINT NOT NULL DEFAULT 0 CHECK (ytd_base_minor >= 0),
  ytd_deducted_minor BIGINT NOT NULL DEFAULT 0 CHECK (ytd_deducted_minor >= 0),
  cert_base_minor    BIGINT NOT NULL DEFAULT 0 CHECK (cert_base_minor >= 0),
  version            BIGINT NOT NULL DEFAULT 0,
  updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (company_code, party, direction, tds_code, tax_year)
);

-- The threshold counter lookup of the register: (party, code, tax year).
CREATE INDEX record_tdsentry_counter ON fi.record ((data ->> 'party'), (data ->> 'tdsCode'), (data ->> 'taxYear')) WHERE kind = 'TDSENTRY';

-- A TDS code is a row of the rate table: whole non-negative numbers, a known basis and base rule, valid-from, a section reference. (Which numbers are right is for the signing accountant.)
ALTER TABLE fi.record ADD CONSTRAINT tdscode_shape CHECK (
  kind <> 'ref.TDSCODE' OR (
    (data ->> 'rateBp') ~ '^[0-9]{1,9}$'
    AND (data ->> 'thresholdSingleMinor') ~ '^[0-9]{1,18}$'
    AND (data ->> 'thresholdAggregateMinor') ~ '^[0-9]{1,18}$'
    AND (data ->> 'thresholdBasis') IN ('SINGLE_OR_AGGREGATE', 'AGGREGATE', 'ANY')
    AND (data ->> 'baseRule') IN ('EX_GST', 'GROSS')
    AND (data ->> 'itAct2025Ref') IS NOT NULL AND (data ->> 'itAct2025Ref') <> ''
    AND (data ->> 'effectiveFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
    AND ((data ->> 'effectiveTo') IS NULL OR ((data ->> 'effectiveTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'effectiveTo') >= (data ->> 'effectiveFrom')))
    AND ((data ->> 'signOffName') IS NULL) = ((data ->> 'signOffDate') IS NULL)
  )
);

-- The code of a party and a lower-deduction certificate.
ALTER TABLE fi.record ADD CONSTRAINT tdsparty_shape CHECK (
  kind <> 'ref.TDSPARTY' OR (
    (data ->> 'direction') IN ('RECEIVABLE', 'PAYABLE')
    AND (data ->> 'tdsCode') IS NOT NULL AND (data ->> 'party') IS NOT NULL
    AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
    AND ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') >= (data ->> 'validFrom')))
  )
);
ALTER TABLE fi.record ADD CONSTRAINT tdscert_shape CHECK (
  kind <> 'ref.TDSCERT' OR (
    (data ->> 'direction') IN ('RECEIVABLE', 'PAYABLE')
    AND (data ->> 'tdsCode') IS NOT NULL AND (data ->> 'party') IS NOT NULL
    AND (data ->> 'rateBp') ~ '^[0-9]{1,9}$'
    AND ((data ->> 'limitMinor') IS NULL OR (data ->> 'limitMinor') ~ '^[0-9]{1,18}$')
    AND (data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') >= (data ->> 'validFrom')
  )
);

-- A deduction entry: a direction, a code, a tax year and whole non-negative amounts. Entries are created by the engine only.
ALTER TABLE fi.record ADD CONSTRAINT tdsentry_shape CHECK (
  kind <> 'TDSENTRY' OR (
    (data ->> 'direction') IN ('RECEIVABLE', 'PAYABLE')
    AND (data ->> 'tdsCode') IS NOT NULL AND (data ->> 'taxYear') IS NOT NULL AND (data ->> 'party') IS NOT NULL
    AND (data ->> 'baseMinor') ~ '^[0-9]{1,18}$' AND (data ->> 'deductedMinor') ~ '^[0-9]{1,18}$'
    AND status IN ('OPEN', 'MATCHED_26AS', 'WRITTEN_OFF', 'REVERSED')
  )
);
