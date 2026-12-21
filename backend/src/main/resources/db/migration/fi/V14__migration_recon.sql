-- WP-15: data-migration reconciliation runs and the controller sign-off record. A run is an immutable snapshot (report JSON + SHA-256) of: legacy trial balance vs ledger balances per
-- account, AR / AP control totals vs the sub-ledger, legacy asset register vs the ledger and the fixed-asset register. Only the sign-off columns and the status may change after insert.
-- ADDITIVE: new table only. Rollback: DROP TABLE fi.migration_recon (it holds sign-off evidence; export it first).
CREATE TABLE fi.migration_recon (
  id            BIGSERIAL PRIMARY KEY,
  company_code  TEXT        NOT NULL,
  cut_over_date DATE        NOT NULL,
  status        TEXT        NOT NULL CHECK (status IN ('OPEN', 'SIGNED_OFF', 'SUPERSEDED')),
  differences   INTEGER     NOT NULL CHECK (differences >= 0),
  report        JSONB       NOT NULL,
  report_hash   TEXT        NOT NULL CHECK (report_hash ~ '^[0-9a-f]{64}$'),
  created_by    TEXT        NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL,
  signed_by     TEXT,
  signed_at     TIMESTAMPTZ,
  sign_note     TEXT,
  -- a signed run names who signed and when; a run with differences cannot be signed without a written explanation
  CONSTRAINT migration_recon_signed CHECK (status = 'OPEN' OR (signed_by IS NOT NULL AND signed_at IS NOT NULL)),
  CONSTRAINT migration_recon_open_unsigned CHECK (status <> 'OPEN' OR (signed_by IS NULL AND signed_at IS NULL)),
  CONSTRAINT migration_recon_note CHECK (differences = 0 OR status = 'OPEN' OR length(btrim(coalesce(sign_note, ''))) >= 10),
  -- four eyes: whoever ran the reconciliation cannot sign it off
  CONSTRAINT migration_recon_four_eyes CHECK (signed_by IS NULL OR signed_by <> created_by)
);
CREATE INDEX migration_recon_company_idx ON fi.migration_recon (company_code, id DESC);
-- at most one current sign-off per company; a newer sign-off supersedes the older
CREATE UNIQUE INDEX migration_recon_one_signed ON fi.migration_recon (company_code) WHERE status = 'SIGNED_OFF';

CREATE FUNCTION fi.migration_recon_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN RAISE EXCEPTION 'fi.migration_recon rows are evidence and cannot be deleted'; END IF;
  IF NEW.company_code <> OLD.company_code OR NEW.cut_over_date <> OLD.cut_over_date OR NEW.differences <> OLD.differences OR NEW.report <> OLD.report
     OR NEW.report_hash <> OLD.report_hash OR NEW.created_by <> OLD.created_by OR NEW.created_at <> OLD.created_at THEN
    RAISE EXCEPTION 'the report of a reconciliation run is an immutable snapshot; run a new reconciliation';
  END IF;
  IF OLD.status = 'SIGNED_OFF' AND (NEW.signed_by IS DISTINCT FROM OLD.signed_by OR NEW.signed_at IS DISTINCT FROM OLD.signed_at OR NEW.sign_note IS DISTINCT FROM OLD.sign_note) THEN
    RAISE EXCEPTION 'a sign-off cannot be changed';
  END IF;
  IF OLD.status = 'SUPERSEDED' AND NEW.status <> 'SUPERSEDED' THEN RAISE EXCEPTION 'a superseded run stays superseded'; END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER migration_recon_immutable BEFORE UPDATE OR DELETE ON fi.migration_recon FOR EACH ROW EXECUTE FUNCTION fi.migration_recon_immutable();
