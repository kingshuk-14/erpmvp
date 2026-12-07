-- Phase 1 (FI core): multi-entity, multi-currency, account determination, AP/AR sub-ledger, year-end close.
-- Upgrades a Phase-0 database IN PLACE without losing data. Existing postings become company code '1000', INR/INR.
-- They keep hash_version = 1 (the original hash encoding), so the old chain still verifies; new entries use hash_version = 2.
-- The only UPDATE of posted rows is the one-off back-fill of the NEW columns of journal_line (see section 5); no existing
-- financial value (account, debit, credit, memo, hash) is touched.
SET search_path = fi;

-- ---- 1. companies and per-company chart assignment -----------------------------------------------------------------------------
CREATE TABLE fi.company (
  company_code              TEXT PRIMARY KEY CHECK (company_code ~ '^[A-Z0-9]{2,6}$'),   -- master record lives in the org module
  local_currency            CHAR(3) NOT NULL CHECK (local_currency ~ '^[A-Z]{3}$'),      -- ledger currency; fixed once postings exist
  group_currency            CHAR(3) NOT NULL CHECK (group_currency ~ '^[A-Z]{3}$'),
  fy_start_month            INT     NOT NULL DEFAULT 4 CHECK (fy_start_month BETWEEN 1 AND 12),
  retained_earnings_account CHAR(6) NOT NULL DEFAULT '320200',
  created_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_by                TEXT NOT NULL DEFAULT 'migration'
);
INSERT INTO fi.company (company_code, local_currency, group_currency)
  SELECT '1000', 'INR', 'INR' WHERE EXISTS (SELECT 1 FROM fi.journal_entry) OR EXISTS (SELECT 1 FROM fi.fiscal_period);

ALTER TABLE fi.account ADD COLUMN recon_type TEXT CHECK (recon_type IN ('AP','AR'));
ALTER TABLE fi.account ADD CONSTRAINT account_recon_shape CHECK (recon_type IS NULL OR
  (NOT is_group AND ((recon_type = 'AR' AND type = 'ASSET') OR (recon_type = 'AP' AND type = 'LIABILITY'))));

-- An account is postable in a company code only when assigned to it (SAP: chart of accounts + company-code segment).
CREATE TABLE fi.company_account (
  company_code TEXT    NOT NULL REFERENCES fi.company(company_code),
  account_code CHAR(6) NOT NULL REFERENCES fi.account(code),
  PRIMARY KEY (company_code, account_code)
);
INSERT INTO fi.company_account (company_code, account_code) SELECT c.company_code, a.code FROM fi.company c CROSS JOIN fi.account a;

-- ---- 2. fiscal periods, chain head, counters: per company ------------------------------------------------------------------------
ALTER TABLE fi.fiscal_period ADD COLUMN company_code TEXT NOT NULL DEFAULT '1000';
ALTER TABLE fi.fiscal_period DROP CONSTRAINT fiscal_period_pkey CASCADE;       -- also drops journal_entry.period_id FK
ALTER TABLE fi.fiscal_period ADD PRIMARY KEY (company_code, id);
ALTER TABLE fi.fiscal_period ADD FOREIGN KEY (company_code) REFERENCES fi.company(company_code);
ALTER TABLE fi.fiscal_period ALTER COLUMN company_code DROP DEFAULT;

ALTER TABLE fi.ledger_head ADD COLUMN company_code TEXT NOT NULL DEFAULT '1000';
ALTER TABLE fi.ledger_head DROP CONSTRAINT ledger_head_pkey;
ALTER TABLE fi.ledger_head DROP COLUMN id;
DELETE FROM fi.ledger_head h WHERE NOT EXISTS (SELECT 1 FROM fi.company c WHERE c.company_code = h.company_code);   -- fresh install: V1's seed row
ALTER TABLE fi.ledger_head ADD PRIMARY KEY (company_code);
ALTER TABLE fi.ledger_head ADD FOREIGN KEY (company_code) REFERENCES fi.company(company_code);
ALTER TABLE fi.ledger_head ALTER COLUMN company_code DROP DEFAULT;
INSERT INTO fi.ledger_head (company_code, last_seq, last_hash) SELECT c.company_code, 0, 'GENESIS' FROM fi.company c
  WHERE NOT EXISTS (SELECT 1 FROM fi.ledger_head h WHERE h.company_code = c.company_code);

ALTER TABLE fi.number_counter ADD COLUMN company_code TEXT NOT NULL DEFAULT '1000';
ALTER TABLE fi.number_counter DROP CONSTRAINT number_counter_pkey;
ALTER TABLE fi.number_counter ADD PRIMARY KEY (company_code, key);
ALTER TABLE fi.number_counter ALTER COLUMN company_code DROP DEFAULT;

-- ---- 3. journal_entry: company, currencies, hash version -----------------------------------------------------------------------------
ALTER TABLE fi.journal_entry ADD COLUMN company_code   TEXT    NOT NULL DEFAULT '1000';
ALTER TABLE fi.journal_entry ADD COLUMN local_currency CHAR(3) NOT NULL DEFAULT 'INR';
ALTER TABLE fi.journal_entry ADD COLUMN group_currency CHAR(3) NOT NULL DEFAULT 'INR';
ALTER TABLE fi.journal_entry ADD COLUMN hash_version   INT     NOT NULL DEFAULT 1 CHECK (hash_version IN (1, 2));
ALTER TABLE fi.journal_entry DROP CONSTRAINT journal_entry_pkey CASCADE;       -- drops journal_line FK and reversal_of FK
ALTER TABLE fi.journal_entry DROP CONSTRAINT journal_entry_seq_key;
ALTER TABLE fi.journal_entry DROP CONSTRAINT journal_entry_reversal_of_key;
ALTER TABLE fi.journal_entry ADD PRIMARY KEY (company_code, number);
ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_seq_key UNIQUE (company_code, seq);
ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_reversal_of_key UNIQUE (company_code, reversal_of);
ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_reversal_of_fkey
  FOREIGN KEY (company_code, reversal_of) REFERENCES fi.journal_entry (company_code, number);
ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_period_fkey
  FOREIGN KEY (company_code, period_id) REFERENCES fi.fiscal_period (company_code, id);
ALTER TABLE fi.journal_entry ADD FOREIGN KEY (company_code) REFERENCES fi.company(company_code);
ALTER TABLE fi.journal_entry DROP CONSTRAINT journal_entry_type_check;
ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_type_check CHECK (type IN ('STANDARD','ADJUSTING','OPENING','REVERSAL','CLOSING'));
ALTER TABLE fi.journal_entry ALTER COLUMN company_code DROP DEFAULT;
ALTER TABLE fi.journal_entry ALTER COLUMN local_currency DROP DEFAULT;
ALTER TABLE fi.journal_entry ALTER COLUMN group_currency DROP DEFAULT;
ALTER TABLE fi.journal_entry ALTER COLUMN hash_version DROP DEFAULT;
DROP INDEX IF EXISTS fi.journal_entry_date_idx;
CREATE INDEX journal_entry_date_idx ON fi.journal_entry (company_code, entry_date);

-- ---- 4. journal_line: company, transaction / local / group amounts, partner ------------------------------------------------------------
-- debit / credit stay the LOCAL (ledger) currency amounts, so every existing query and the double-entry rule keep their meaning.
ALTER TABLE fi.journal_line ADD COLUMN company_code TEXT    NOT NULL DEFAULT '1000';
ALTER TABLE fi.journal_line ADD COLUMN txn_currency CHAR(3) NOT NULL DEFAULT 'INR';
ALTER TABLE fi.journal_line ADD COLUMN txn_debit    BIGINT  NOT NULL DEFAULT 0;
ALTER TABLE fi.journal_line ADD COLUMN txn_credit   BIGINT  NOT NULL DEFAULT 0;
ALTER TABLE fi.journal_line ADD COLUMN rate         NUMERIC(20,10) NOT NULL DEFAULT 1 CHECK (rate > 0);   -- txn -> local
ALTER TABLE fi.journal_line ADD COLUMN group_debit  BIGINT  NOT NULL DEFAULT 0;
ALTER TABLE fi.journal_line ADD COLUMN group_credit BIGINT  NOT NULL DEFAULT 0;
ALTER TABLE fi.journal_line ADD COLUMN partner_id   TEXT;                           -- business partner (masterdata) on sub-ledger lines

-- 5. one-off back-fill of the NEW columns for Phase-0 rows (INR everywhere: txn = group = local). Immutability trigger is
-- disabled only for this statement and re-enabled in the same transaction.
ALTER TABLE fi.journal_line DISABLE TRIGGER journal_line_immutable;
UPDATE fi.journal_line SET txn_debit = debit, txn_credit = credit, group_debit = debit, group_credit = credit;
ALTER TABLE fi.journal_line ENABLE TRIGGER journal_line_immutable;

ALTER TABLE fi.journal_line DROP CONSTRAINT journal_line_pkey;
ALTER TABLE fi.journal_line ADD PRIMARY KEY (company_code, entry_number, line_no);
ALTER TABLE fi.journal_line ADD CONSTRAINT journal_line_entry_fkey
  FOREIGN KEY (company_code, entry_number) REFERENCES fi.journal_entry (company_code, number);
ALTER TABLE fi.journal_line ADD CONSTRAINT journal_line_amount_consistency CHECK (
  txn_debit >= 0 AND txn_credit >= 0 AND group_debit >= 0 AND group_credit >= 0
  AND ((debit > 0) = (txn_debit > 0)) AND ((credit > 0) = (txn_credit > 0))
  AND (group_debit = 0 OR debit > 0) AND (group_credit = 0 OR credit > 0));
ALTER TABLE fi.journal_line ALTER COLUMN company_code DROP DEFAULT;
ALTER TABLE fi.journal_line ALTER COLUMN txn_currency DROP DEFAULT;
ALTER TABLE fi.journal_line ALTER COLUMN txn_debit DROP DEFAULT;
ALTER TABLE fi.journal_line ALTER COLUMN txn_credit DROP DEFAULT;
ALTER TABLE fi.journal_line ALTER COLUMN rate DROP DEFAULT;
ALTER TABLE fi.journal_line ALTER COLUMN group_debit DROP DEFAULT;
ALTER TABLE fi.journal_line ALTER COLUMN group_credit DROP DEFAULT;
DROP INDEX IF EXISTS fi.journal_line_account_idx;
CREATE INDEX journal_line_account_idx ON fi.journal_line (company_code, account_code);

-- ---- 6. guards, now company aware -----------------------------------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fi.journal_entry_guard() RETURNS trigger AS $$
DECLARE st TEXT; lc CHAR(3); gc CHAR(3);
BEGIN
  SELECT local_currency, group_currency INTO lc, gc FROM fi.company WHERE company_code = NEW.company_code FOR SHARE;
  IF lc IS NULL THEN RAISE EXCEPTION 'Company code % is not set up in Finance', NEW.company_code; END IF;
  IF NEW.local_currency <> lc OR NEW.group_currency <> gc THEN
    RAISE EXCEPTION 'Entry currencies % / % do not match company % (% / %)', NEW.local_currency, NEW.group_currency, NEW.company_code, lc, gc;
  END IF;
  SELECT status INTO st FROM fi.fiscal_period WHERE company_code = NEW.company_code AND id = NEW.period_id FOR SHARE;
  IF st IS NULL THEN RAISE EXCEPTION 'Fiscal period % does not exist', NEW.period_id; END IF;
  IF st <> 'OPEN' THEN RAISE EXCEPTION 'Fiscal period % is closed', NEW.period_id; END IF;
  IF to_char(NEW.entry_date, 'YYYY-MM') <> NEW.period_id THEN
    RAISE EXCEPTION 'Entry date % does not belong to period %', NEW.entry_date, NEW.period_id;
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;

CREATE OR REPLACE FUNCTION fi.journal_line_guard() RETURNS trigger AS $$
DECLARE g BOOLEAN; a BOOLEAN; r TEXT;
BEGIN
  SELECT is_group, active, recon_type INTO g, a, r FROM fi.account WHERE code = NEW.account_code FOR SHARE;
  IF g IS NULL THEN RAISE EXCEPTION 'Account % does not exist', NEW.account_code; END IF;
  IF g THEN RAISE EXCEPTION 'Account % is a group account', NEW.account_code; END IF;
  IF NOT a THEN RAISE EXCEPTION 'Account % is inactive', NEW.account_code; END IF;
  IF NOT EXISTS (SELECT 1 FROM fi.company_account WHERE company_code = NEW.company_code AND account_code = NEW.account_code) THEN
    RAISE EXCEPTION 'Account % is not assigned to company code %', NEW.account_code, NEW.company_code;
  END IF;
  IF r IS NOT NULL AND NEW.partner_id IS NULL THEN
    RAISE EXCEPTION 'Account % is a % reconciliation account: a business partner is required', NEW.account_code, r;
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;

CREATE OR REPLACE FUNCTION fi.assert_entry_balanced() RETURNS trigger AS $$
DECLARE cc TEXT; n TEXT; d BIGINT; c BIGINT; gd BIGINT; gc BIGINT; cnt INT;
BEGIN
  IF TG_TABLE_NAME = 'journal_entry' THEN cc := NEW.company_code; n := NEW.number; ELSE cc := NEW.company_code; n := NEW.entry_number; END IF;
  SELECT COALESCE(SUM(debit),0), COALESCE(SUM(credit),0), COALESCE(SUM(group_debit),0), COALESCE(SUM(group_credit),0), COUNT(*)
    INTO d, c, gd, gc, cnt FROM fi.journal_line WHERE company_code = cc AND entry_number = n;
  IF cnt < 2 THEN RAISE EXCEPTION 'Entry % must have at least two lines', n; END IF;
  IF d <> c THEN RAISE EXCEPTION 'Entry % is out of balance (debit %, credit %)', n, d, c; END IF;
  IF gd <> gc THEN RAISE EXCEPTION 'Entry % is out of balance in group currency (debit %, credit %)', n, gd, gc; END IF;
  RETURN NULL;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;

-- ---- 7. account determination (OBYC/VKOA idea) --------------------------------------------------------------------------------------
-- An event is a posting template: lines say debit/credit, WHICH account key, and WHICH amount component the caller supplies.
CREATE TABLE fi.posting_event (
  code        TEXT PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]{2,39}$'),
  description TEXT NOT NULL CHECK (description <> ''),
  active      BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE fi.posting_event_line (
  event_code  TEXT NOT NULL REFERENCES fi.posting_event(code),
  line_no     INT  NOT NULL,
  side        CHAR(1) NOT NULL CHECK (side IN ('D','C')),
  account_key TEXT NOT NULL CHECK (account_key ~ '^[A-Z][A-Z0-9_]{1,39}$'),
  component   TEXT NOT NULL CHECK (component ~ '^[A-Z][A-Z0-9_]{1,19}$'),
  subledger   TEXT CHECK (subledger IN ('AP','AR')),
  optional    BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (event_code, line_no)
);
-- A rule maps (event, account key, dimensions) to a GL account. '*' = any. The most specific matching rule wins
-- (precedence: company > tax code > partner group > material group > plant); the key is unique so there are no ties.
CREATE TABLE fi.determination_rule (
  id             BIGSERIAL PRIMARY KEY,
  event_code     TEXT NOT NULL REFERENCES fi.posting_event(code),
  account_key    TEXT NOT NULL CHECK (account_key ~ '^[A-Z][A-Z0-9_]{1,39}$'),
  company_code   TEXT NOT NULL DEFAULT '*',
  material_group TEXT NOT NULL DEFAULT '*',
  plant          TEXT NOT NULL DEFAULT '*',
  partner_group  TEXT NOT NULL DEFAULT '*',
  tax_code       TEXT NOT NULL DEFAULT '*',
  account_code   CHAR(6) NOT NULL REFERENCES fi.account(code),
  description    TEXT NOT NULL DEFAULT '',
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     TIMESTAMPTZ NOT NULL,
  created_by     TEXT NOT NULL,
  CONSTRAINT determination_rule_key UNIQUE (event_code, account_key, company_code, material_group, plant, partner_group, tax_code),
  CONSTRAINT determination_rule_dims CHECK (company_code <> '' AND material_group <> '' AND plant <> '' AND partner_group <> '' AND tax_code <> '')
);

INSERT INTO fi.posting_event (code, description) VALUES
 ('GR_FOR_PO',                  'Goods receipt against a purchase order (stock vs GR/IR clearing)'),
 ('INVOICE_RECEIPT',            'Vendor invoice (GR/IR clearing and input tax vs vendor payable)'),
 ('SALES_BILLING',              'Customer billing (customer receivable vs revenue and output tax)'),
 ('VENDOR_PAYMENT',             'Payment to a vendor (vendor payable vs bank)'),
 ('CUSTOMER_RECEIPT',           'Receipt from a customer (bank vs customer receivable)'),
 ('DEPRECIATION_RUN',           'Periodic depreciation (expense vs accumulated depreciation)'),
 ('PAYROLL_POSTING',            'Payroll posting, simplified (salary expense vs payable)'),
 ('PRODUCTION_ORDER_SETTLEMENT','Production order settlement (finished goods vs production cost clearing)'),
 ('FX_REVALUATION',             'Unrealised exchange differences on open foreign-currency items (used by the revaluation run only)');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('GR_FOR_PO',1,'D','INVENTORY','VALUE',NULL,false), ('GR_FOR_PO',2,'C','GR_IR_CLEARING','VALUE',NULL,false),
 ('INVOICE_RECEIPT',1,'D','GR_IR_CLEARING','NET',NULL,false), ('INVOICE_RECEIPT',2,'D','INPUT_TAX','TAX',NULL,true),
 ('INVOICE_RECEIPT',3,'C','AP_RECON','GROSS','AP',false),
 ('SALES_BILLING',1,'D','AR_RECON','GROSS','AR',false), ('SALES_BILLING',2,'C','REVENUE','NET',NULL,false),
 ('SALES_BILLING',3,'C','OUTPUT_TAX','TAX',NULL,true),
 ('VENDOR_PAYMENT',1,'D','AP_RECON','AMOUNT','AP',false), ('VENDOR_PAYMENT',2,'C','BANK','AMOUNT',NULL,false),
 ('CUSTOMER_RECEIPT',1,'D','BANK','AMOUNT',NULL,false), ('CUSTOMER_RECEIPT',2,'C','AR_RECON','AMOUNT','AR',false),
 ('DEPRECIATION_RUN',1,'D','DEPRECIATION_EXPENSE','AMOUNT',NULL,false), ('DEPRECIATION_RUN',2,'C','ACCUMULATED_DEPRECIATION','AMOUNT',NULL,false),
 ('PAYROLL_POSTING',1,'D','SALARY_EXPENSE','GROSS',NULL,false), ('PAYROLL_POSTING',2,'C','SALARY_PAYABLE','GROSS',NULL,false),
 ('PRODUCTION_ORDER_SETTLEMENT',1,'D','FINISHED_GOODS_INVENTORY','VALUE',NULL,false),
 ('PRODUCTION_ORDER_SETTLEMENT',2,'C','PRODUCTION_COST_CLEARING','VALUE',NULL,false);

-- Insert-only record of which business document produced which FI document; also the idempotency guard (one posting per source and event).
CREATE TABLE fi.posting_ref (
  company_code  TEXT NOT NULL REFERENCES fi.company(company_code),
  source_module TEXT NOT NULL CHECK (source_module ~ '^[a-z][a-z0-9_]{1,19}$'),
  source_type   TEXT NOT NULL CHECK (source_type ~ '^[A-Z][A-Z0-9_]{1,31}$'),
  source_id     TEXT NOT NULL CHECK (source_id <> ''),
  business_event TEXT NOT NULL,
  entry_number  TEXT NOT NULL,
  posted_by     TEXT NOT NULL,
  posted_at     TIMESTAMPTZ NOT NULL,
  trace         TEXT NOT NULL DEFAULT '',                -- which rule produced which account, for audit and the AI explainer
  PRIMARY KEY (company_code, source_module, source_type, source_id, business_event),
  FOREIGN KEY (company_code, entry_number) REFERENCES fi.journal_entry (company_code, number)
);

-- ---- 8. AP / AR sub-ledger skeleton ------------------------------------------------------------------------------------------------------
CREATE TABLE fi.clearing (
  id            BIGSERIAL PRIMARY KEY,
  company_code  TEXT NOT NULL REFERENCES fi.company(company_code),
  subledger     TEXT NOT NULL CHECK (subledger IN ('AP','AR')),
  partner_id    TEXT NOT NULL,
  kind          TEXT NOT NULL CHECK (kind IN ('MANUAL','REVERSAL')),
  note          TEXT NOT NULL DEFAULT '',
  cleared_at    TIMESTAMPTZ NOT NULL,
  cleared_by    TEXT NOT NULL
);
-- amount_* are signed so that an invoice is positive and a payment / credit memo negative, per sub-ledger:
-- AR (debit-normal): debit - credit; AP (credit-normal): credit - debit.
CREATE TABLE fi.open_item (
  id             BIGSERIAL PRIMARY KEY,
  company_code   TEXT NOT NULL,
  subledger      TEXT NOT NULL CHECK (subledger IN ('AP','AR')),
  partner_id     TEXT NOT NULL CHECK (partner_id <> ''),
  entry_number   TEXT NOT NULL,
  line_no        INT  NOT NULL,
  account_code   CHAR(6) NOT NULL REFERENCES fi.account(code),
  item_date      DATE NOT NULL,
  currency       CHAR(3) NOT NULL,
  amount_txn     BIGINT NOT NULL CHECK (amount_txn <> 0),
  amount_local   BIGINT NOT NULL CHECK (amount_local <> 0),
  residual_txn   BIGINT NOT NULL,
  residual_local BIGINT NOT NULL,
  status         TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLEARED')),
  clearing_id    BIGINT REFERENCES fi.clearing(id),
  FOREIGN KEY (company_code, entry_number, line_no) REFERENCES fi.journal_line (company_code, entry_number, line_no),
  UNIQUE (company_code, entry_number, line_no),
  CONSTRAINT open_item_residual_shape CHECK (
    (status = 'CLEARED' AND residual_txn = 0 AND residual_local = 0 AND clearing_id IS NOT NULL)
    OR (status = 'OPEN' AND residual_txn <> 0 AND residual_local <> 0 AND sign(residual_txn) = sign(amount_txn) AND sign(residual_local) = sign(amount_local)
        AND abs(residual_txn) <= abs(amount_txn) AND abs(residual_local) <= abs(amount_local)))
);
CREATE INDEX open_item_partner_idx ON fi.open_item (company_code, subledger, partner_id, status);

-- ---- 9. year-end close ------------------------------------------------------------------------------------------------------------------------
CREATE TABLE fi.fiscal_year_close (
  company_code TEXT NOT NULL REFERENCES fi.company(company_code),
  fy           INT  NOT NULL,
  closed_at    TIMESTAMPTZ NOT NULL,
  closed_by    TEXT NOT NULL,
  retained_earnings_account CHAR(6) NOT NULL,
  closing_entries TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (company_code, fy)
);
-- Balance-sheet balances at the end of a closed year (after the P&L was closed to retained earnings): the opening position of the next year.
CREATE TABLE fi.carry_forward (
  company_code TEXT NOT NULL,
  fy           INT  NOT NULL,
  ledger       TEXT NOT NULL CHECK (ledger IN ('IND_AS','US_GAAP')),
  account_code CHAR(6) NOT NULL REFERENCES fi.account(code),
  debit        BIGINT NOT NULL CHECK (debit >= 0),
  credit       BIGINT NOT NULL CHECK (credit >= 0),
  PRIMARY KEY (company_code, fy, ledger, account_code),
  FOREIGN KEY (company_code, fy) REFERENCES fi.fiscal_year_close (company_code, fy),
  CHECK ((debit > 0) <> (credit > 0))
);

CREATE FUNCTION fi.period_guard() RETURNS trigger AS $$
BEGIN
  IF OLD.status = 'CLOSED' AND NEW.status = 'OPEN' AND EXISTS
     (SELECT 1 FROM fi.fiscal_year_close c WHERE c.company_code = NEW.company_code AND c.fy = NEW.fy) THEN
    RAISE EXCEPTION 'Fiscal year % of company % is closed for good; its periods cannot be reopened', NEW.fy, NEW.company_code;
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;
CREATE TRIGGER fiscal_period_guard BEFORE UPDATE ON fi.fiscal_period FOR EACH ROW EXECUTE FUNCTION fi.period_guard();

CREATE TRIGGER posting_ref_immutable BEFORE UPDATE OR DELETE ON fi.posting_ref FOR EACH ROW EXECUTE FUNCTION fi.forbid_change();
CREATE TRIGGER fiscal_year_close_immutable BEFORE UPDATE OR DELETE ON fi.fiscal_year_close FOR EACH ROW EXECUTE FUNCTION fi.forbid_change();
CREATE TRIGGER carry_forward_immutable BEFORE UPDATE OR DELETE ON fi.carry_forward FOR EACH ROW EXECUTE FUNCTION fi.forbid_change();
