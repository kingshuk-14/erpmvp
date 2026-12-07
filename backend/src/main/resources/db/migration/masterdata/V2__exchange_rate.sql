-- Exchange-rate table (master data). One row = "1 unit of from_currency is worth `rate` units of to_currency" from valid_from on,
-- for a rate type (M = standard/average rate used by postings by default). Rows are history: insert-only.
-- The rate in force on a date is the row with the latest valid_from <= that date.
CREATE TABLE masterdata.exchange_rate (
  from_currency CHAR(3) NOT NULL REFERENCES masterdata.currency(code),
  to_currency   CHAR(3) NOT NULL REFERENCES masterdata.currency(code),
  rate_type     TEXT    NOT NULL DEFAULT 'M' CHECK (rate_type ~ '^[A-Z0-9]{1,4}$'),
  valid_from    DATE    NOT NULL,
  rate          NUMERIC(20,10) NOT NULL CHECK (rate > 0),
  created_at    TIMESTAMPTZ NOT NULL,
  created_by    TEXT NOT NULL,
  PRIMARY KEY (from_currency, to_currency, rate_type, valid_from),
  CONSTRAINT exchange_rate_distinct CHECK (from_currency <> to_currency)
);

CREATE FUNCTION masterdata.forbid_rate_change() RETURNS trigger AS $$
BEGIN RAISE EXCEPTION 'Exchange rates are history: add a rate with a later valid-from date instead'; END $$
  LANGUAGE plpgsql SET search_path = masterdata, pg_catalog;
CREATE TRIGGER exchange_rate_immutable BEFORE UPDATE OR DELETE ON masterdata.exchange_rate
  FOR EACH ROW EXECUTE FUNCTION masterdata.forbid_rate_change();
