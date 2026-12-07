-- AlphaVyne Finance core ledger (PostgreSQL 14+).
-- Money is BIGINT minor units (paise). Rules the application also checks are enforced here too,
-- so no other client (script, BI tool, future module) can corrupt the ledger.

-- Module schema: all objects live in schema fi (see docs/DECISIONS.md D-003).
CREATE SCHEMA IF NOT EXISTS fi;
SET search_path = fi;

CREATE TABLE account (
  code         CHAR(6)  PRIMARY KEY CHECK (code ~ '^[1-5][0-9]{5}$'),
  name         TEXT     NOT NULL CHECK (length(btrim(name)) > 0),
  type         TEXT     NOT NULL CHECK (type IN ('ASSET','LIABILITY','EQUITY','INCOME','EXPENSE')),
  is_group     BOOLEAN  NOT NULL DEFAULT FALSE,
  parent_code  CHAR(6)  REFERENCES account(code),
  active       BOOLEAN  NOT NULL DEFAULT TRUE,
  ind_as_line  TEXT,
  gaap_line    TEXT,
  CONSTRAINT account_postable_has_mapping
    CHECK (is_group OR (ind_as_line IS NOT NULL AND gaap_line IS NOT NULL)),
  CONSTRAINT account_group_has_no_mapping
    CHECK (NOT is_group OR (ind_as_line IS NULL AND gaap_line IS NULL))
);

CREATE TABLE fiscal_period (
  id      CHAR(7) PRIMARY KEY CHECK (id ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),   -- YYYY-MM
  fy      INT     NOT NULL,                                                 -- fiscal year start (Apr)
  status  TEXT    NOT NULL CHECK (status IN ('OPEN','CLOSED'))
);

-- Single-row head of the hash chain. Posting locks it (SELECT ... FOR UPDATE), which serialises
-- postings so sequence numbers and the chain have no gaps or forks.
CREATE TABLE ledger_head (
  id        INT    PRIMARY KEY CHECK (id = 1),
  last_seq  BIGINT NOT NULL,
  last_hash TEXT   NOT NULL
);
INSERT INTO ledger_head (id, last_seq, last_hash) VALUES (1, 0, 'GENESIS');

CREATE TABLE number_counter (
  key        TEXT   PRIMARY KEY,       -- e.g. JV/26-27
  last_value BIGINT NOT NULL
);

CREATE TABLE journal_entry (
  seq          BIGINT      NOT NULL UNIQUE,
  number       TEXT        PRIMARY KEY,
  entry_date   DATE        NOT NULL,
  period_id    CHAR(7)     NOT NULL REFERENCES fiscal_period(id),
  fy           INT         NOT NULL,
  type         TEXT        NOT NULL CHECK (type IN ('STANDARD','ADJUSTING','OPENING','REVERSAL')),
  scope        TEXT        NOT NULL CHECK (scope IN ('ALL','IND_AS','US_GAAP')),
  narration    TEXT        NOT NULL CHECK (length(btrim(narration)) > 0),
  reference    TEXT        NOT NULL DEFAULT '',
  reversal_of  TEXT        UNIQUE REFERENCES journal_entry(number),   -- an entry can be reversed once
  posted_by    TEXT        NOT NULL,
  posted_at    TIMESTAMPTZ NOT NULL,
  prev_hash    TEXT        NOT NULL,
  hash         TEXT        NOT NULL,
  CONSTRAINT reversal_link CHECK ((type = 'REVERSAL') = (reversal_of IS NOT NULL))
);
CREATE INDEX journal_entry_date_idx ON journal_entry (entry_date);

CREATE TABLE journal_line (
  entry_number TEXT    NOT NULL REFERENCES journal_entry(number),
  line_no      INT     NOT NULL,
  account_code CHAR(6) NOT NULL REFERENCES account(code),
  debit        BIGINT  NOT NULL DEFAULT 0 CHECK (debit  >= 0),
  credit       BIGINT  NOT NULL DEFAULT 0 CHECK (credit >= 0),
  memo         TEXT    NOT NULL DEFAULT '',
  PRIMARY KEY (entry_number, line_no),
  CONSTRAINT one_side_only CHECK ((debit > 0) <> (credit > 0))        -- exactly one side, non-zero
);
CREATE INDEX journal_line_account_idx ON journal_line (account_code);

CREATE TABLE audit_log (
  id       BIGSERIAL   PRIMARY KEY,
  at       TIMESTAMPTZ NOT NULL,
  username TEXT        NOT NULL,
  action   TEXT        NOT NULL,
  detail   TEXT        NOT NULL
);

-- ---- Guards -----------------------------------------------------------------------------

-- Entry may only be inserted into an existing OPEN period that matches its date.
-- FOR SHARE makes a concurrent "close period" wait until this posting commits.
CREATE FUNCTION journal_entry_guard() RETURNS trigger AS $$
DECLARE st TEXT;
BEGIN
  SELECT status INTO st FROM fiscal_period WHERE id = NEW.period_id FOR SHARE;
  IF st IS NULL THEN RAISE EXCEPTION 'Fiscal period % does not exist', NEW.period_id; END IF;
  IF st <> 'OPEN' THEN RAISE EXCEPTION 'Fiscal period % is closed', NEW.period_id; END IF;
  IF to_char(NEW.entry_date, 'YYYY-MM') <> NEW.period_id THEN
    RAISE EXCEPTION 'Entry date % does not belong to period %', NEW.entry_date, NEW.period_id;
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;
CREATE TRIGGER journal_entry_guard BEFORE INSERT ON journal_entry
  FOR EACH ROW EXECUTE FUNCTION journal_entry_guard();

-- Lines may only post to active, non-group accounts.
CREATE FUNCTION journal_line_guard() RETURNS trigger AS $$
DECLARE g BOOLEAN; a BOOLEAN;
BEGIN
  SELECT is_group, active INTO g, a FROM account WHERE code = NEW.account_code FOR SHARE;
  IF g IS NULL THEN RAISE EXCEPTION 'Account % does not exist', NEW.account_code; END IF;
  IF g THEN RAISE EXCEPTION 'Account % is a group account', NEW.account_code; END IF;
  IF NOT a THEN RAISE EXCEPTION 'Account % is inactive', NEW.account_code; END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;
CREATE TRIGGER journal_line_guard BEFORE INSERT ON journal_line
  FOR EACH ROW EXECUTE FUNCTION journal_line_guard();

-- Double-entry invariant, checked at COMMIT: >= 2 lines and total debit = total credit.
-- Registered on both tables so an entry with no lines, or lines added later, is caught.
CREATE FUNCTION assert_entry_balanced() RETURNS trigger AS $$
DECLARE n TEXT; d BIGINT; c BIGINT; cnt INT;
BEGIN
  IF TG_TABLE_NAME = 'journal_entry' THEN n := NEW.number; ELSE n := NEW.entry_number; END IF;
  SELECT COALESCE(SUM(debit),0), COALESCE(SUM(credit),0), COUNT(*) INTO d, c, cnt
    FROM journal_line WHERE entry_number = n;
  IF cnt < 2 THEN RAISE EXCEPTION 'Entry % must have at least two lines', n; END IF;
  IF d <> c THEN RAISE EXCEPTION 'Entry % is out of balance (debit %, credit %)', n, d, c; END IF;
  RETURN NULL;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;
CREATE CONSTRAINT TRIGGER journal_entry_balanced AFTER INSERT ON journal_entry
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_entry_balanced();
CREATE CONSTRAINT TRIGGER journal_line_balanced AFTER INSERT ON journal_line
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION assert_entry_balanced();

-- Posted rows are immutable: corrections are made by posting a reversal.
CREATE FUNCTION forbid_change() RETURNS trigger AS $$
BEGIN RAISE EXCEPTION 'Posted ledger rows are immutable; post a reversal instead'; END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;
CREATE TRIGGER journal_entry_immutable BEFORE UPDATE OR DELETE ON journal_entry
  FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER journal_line_immutable BEFORE UPDATE OR DELETE ON journal_line
  FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER journal_entry_no_truncate BEFORE TRUNCATE ON journal_entry
  FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();
CREATE TRIGGER journal_line_no_truncate BEFORE TRUNCATE ON journal_line
  FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();
CREATE TRIGGER audit_log_immutable BEFORE UPDATE OR DELETE ON audit_log
  FOR EACH ROW EXECUTE FUNCTION forbid_change();
