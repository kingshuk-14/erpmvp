-- Go-live gate (A-812, wave 9). ADDITIVE: three nullable columns, CHECK constraints and a replaced trigger function on fi.migration_recon. Existing rows are unaffected (the columns are NULL).
-- A run WITH differences is signed by the normal signer (signed_by) and countersigned by a second, separately permissioned person (second_signed_by, permission fi.migration_recon.signoff_difference)
-- with a written explanation. Nobody signs twice: the second signer is neither the person who ran the reconciliation nor the first signer. No single-person exception exists.
-- Rollback: the columns can stay; set fi.migration.go_live_gate=false (dev only).
ALTER TABLE fi.migration_recon ADD COLUMN second_signed_by TEXT, ADD COLUMN second_signed_at TIMESTAMPTZ, ADD COLUMN second_sign_note TEXT;
ALTER TABLE fi.migration_recon ADD CONSTRAINT migration_recon_second_complete CHECK ((second_signed_by IS NULL) = (second_signed_at IS NULL));
ALTER TABLE fi.migration_recon ADD CONSTRAINT migration_recon_second_distinct CHECK (second_signed_by IS NULL OR (status <> 'OPEN' AND signed_by IS NOT NULL AND second_signed_by <> created_by AND second_signed_by <> signed_by));
ALTER TABLE fi.migration_recon ADD CONSTRAINT migration_recon_second_note CHECK (second_signed_by IS NULL OR length(btrim(coalesce(second_sign_note, ''))) >= 10);
ALTER TABLE fi.migration_recon ADD CONSTRAINT migration_recon_second_only_with_differences CHECK (second_signed_by IS NULL OR differences > 0);

CREATE OR REPLACE FUNCTION fi.migration_recon_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN RAISE EXCEPTION 'fi.migration_recon rows are evidence and cannot be deleted'; END IF;
  IF NEW.company_code <> OLD.company_code OR NEW.cut_over_date <> OLD.cut_over_date OR NEW.differences <> OLD.differences OR NEW.report <> OLD.report
     OR NEW.report_hash <> OLD.report_hash OR NEW.created_by <> OLD.created_by OR NEW.created_at <> OLD.created_at THEN
    RAISE EXCEPTION 'the report of a reconciliation run is an immutable snapshot; run a new reconciliation';
  END IF;
  IF OLD.status = 'SIGNED_OFF' AND (NEW.signed_by IS DISTINCT FROM OLD.signed_by OR NEW.signed_at IS DISTINCT FROM OLD.signed_at OR NEW.sign_note IS DISTINCT FROM OLD.sign_note) THEN
    RAISE EXCEPTION 'a sign-off cannot be changed';
  END IF;
  IF OLD.second_signed_by IS NOT NULL AND (NEW.second_signed_by IS DISTINCT FROM OLD.second_signed_by OR NEW.second_signed_at IS DISTINCT FROM OLD.second_signed_at OR NEW.second_sign_note IS DISTINCT FROM OLD.second_sign_note) THEN
    RAISE EXCEPTION 'a countersignature cannot be changed';
  END IF;
  IF OLD.status = 'SUPERSEDED' AND NEW.status <> 'SUPERSEDED' THEN RAISE EXCEPTION 'a superseded run stays superseded'; END IF;
  RETURN NEW;
END $$;
