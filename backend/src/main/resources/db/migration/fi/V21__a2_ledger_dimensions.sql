-- Wave A2 ledger dimensions (approval A-1300, Chairman 2026-12-09): cost centre, profit centre, segment, project and WBS element on every journal line.
-- ADDITIVE ONLY: five NULLABLE columns on fi.journal_line, partial indexes, one relaxed CHECK (hash_version may also be 3), one new guard trigger and one CHECK for the new reference kind.
-- NOTHING is rewritten: no existing row is updated (the immutability triggers stay on), no existing entry changes its hash, and an entry posted without dimensions keeps hash_version 2 and
-- stores NULL in all five columns, which is exactly the row of today. The application writes dimensions only while fi.ledger.dimensions.enabled is on (default off).
--
-- Hash version 3 (fi.internal.domain.Hashing): version 2 plus, per line, cost centre, profit centre, segment, project, WBS ('-' when absent). Chosen per entry: an entry with at least one
-- dimension is version 3, every other entry stays version 2. Entries of version 1 and 2 verify exactly as before.
--
-- Rollback (only while no entry of hash_version 3 exists; afterwards the dimensions are part of the audited ledger and must stay):
--   DROP TRIGGER journal_line_dimensions_guard ON fi.journal_line; DROP FUNCTION fi.journal_line_dimensions_guard();
--   DROP INDEX fi.journal_line_cost_centre_idx, fi.journal_line_profit_centre_idx, fi.journal_line_segment_idx, fi.journal_line_project_idx, fi.journal_line_wbs_idx;
--   ALTER TABLE fi.journal_line DROP CONSTRAINT journal_line_dimensions_shape;
--   ALTER TABLE fi.journal_line DROP COLUMN cost_centre, DROP COLUMN profit_centre, DROP COLUMN segment, DROP COLUMN project_code, DROP COLUMN wbs_code;
--   ALTER TABLE fi.journal_entry DROP CONSTRAINT journal_entry_hash_version_check; ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_hash_version_check CHECK (hash_version IN (1, 2));
--   ALTER TABLE fi.record DROP CONSTRAINT ledgerdimrule_shape;

ALTER TABLE fi.journal_line ADD COLUMN cost_centre   TEXT;
ALTER TABLE fi.journal_line ADD COLUMN profit_centre TEXT;
ALTER TABLE fi.journal_line ADD COLUMN segment       TEXT;
ALTER TABLE fi.journal_line ADD COLUMN project_code  TEXT;
ALTER TABLE fi.journal_line ADD COLUMN wbs_code      TEXT;

-- A dimension is absent (NULL) or a non-blank code of at most 40 characters; never an empty string.
ALTER TABLE fi.journal_line ADD CONSTRAINT journal_line_dimensions_shape CHECK (
  (cost_centre   IS NULL OR (btrim(cost_centre)   <> '' AND length(cost_centre)   <= 40))
  AND (profit_centre IS NULL OR (btrim(profit_centre) <> '' AND length(profit_centre) <= 40))
  AND (segment       IS NULL OR (btrim(segment)       <> '' AND length(segment)       <= 40))
  AND (project_code  IS NULL OR (btrim(project_code)  <> '' AND length(project_code)  <= 40))
  AND (wbs_code      IS NULL OR (btrim(wbs_code)      <> '' AND length(wbs_code)      <= 40))
);

-- Version 3 may now be written (the CHECK of V2 allowed 1 and 2).
ALTER TABLE fi.journal_entry DROP CONSTRAINT journal_entry_hash_version_check;
ALTER TABLE fi.journal_entry ADD CONSTRAINT journal_entry_hash_version_check CHECK (hash_version IN (1, 2, 3));

-- A line may carry a dimension only if its entry is hashed with version 3: a dimension outside the hash would be a hole in the audit chain. The entry row is inserted before its lines.
CREATE OR REPLACE FUNCTION fi.journal_line_dimensions_guard() RETURNS trigger AS $$
DECLARE v INT;
BEGIN
  IF NEW.cost_centre IS NOT NULL OR NEW.profit_centre IS NOT NULL OR NEW.segment IS NOT NULL OR NEW.project_code IS NOT NULL OR NEW.wbs_code IS NOT NULL THEN
    SELECT hash_version INTO v FROM fi.journal_entry WHERE company_code = NEW.company_code AND number = NEW.entry_number;
    IF v IS NULL OR v < 3 THEN
      RAISE EXCEPTION 'Entry % carries ledger dimensions but is not hashed with hash version 3', NEW.entry_number;
    END IF;
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;
CREATE TRIGGER journal_line_dimensions_guard BEFORE INSERT ON fi.journal_line FOR EACH ROW EXECUTE FUNCTION fi.journal_line_dimensions_guard();

-- Reports by dimension read the lines of a company by dimension value (partial: lines without the dimension, the whole ledger before the switch, are not indexed).
CREATE INDEX journal_line_cost_centre_idx   ON fi.journal_line (company_code, cost_centre)   WHERE cost_centre   IS NOT NULL;
CREATE INDEX journal_line_profit_centre_idx ON fi.journal_line (company_code, profit_centre) WHERE profit_centre IS NOT NULL;
CREATE INDEX journal_line_segment_idx       ON fi.journal_line (company_code, segment)       WHERE segment       IS NOT NULL;
CREATE INDEX journal_line_project_idx       ON fi.journal_line (company_code, project_code)  WHERE project_code  IS NOT NULL;
CREATE INDEX journal_line_wbs_idx           ON fi.journal_line (company_code, wbs_code)      WHERE wbs_code      IS NOT NULL;

-- Reference kind LEDGER_DIM_RULE (dimension control per account): the code is a six-digit account, each control is REQUIRED, OPTIONAL or FORBIDDEN, a default is a short code.
ALTER TABLE fi.record ADD CONSTRAINT ledgerdimrule_shape CHECK (
  kind <> 'ref.LEDGER_DIM_RULE' OR (
    COALESCE(number ~ '^[1-5][0-9]{5}$', false)
    AND ((data ->> 'costCentre')   IS NULL OR (data ->> 'costCentre')   IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
    AND ((data ->> 'profitCentre') IS NULL OR (data ->> 'profitCentre') IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
    AND ((data ->> 'segment')      IS NULL OR (data ->> 'segment')      IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
    AND ((data ->> 'project')      IS NULL OR (data ->> 'project')      IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
    AND ((data ->> 'wbs')          IS NULL OR (data ->> 'wbs')          IN ('REQUIRED', 'OPTIONAL', 'FORBIDDEN'))
    AND ((data ->> 'defaultCostCentre')   IS NULL OR (btrim(data ->> 'defaultCostCentre')   <> '' AND length(data ->> 'defaultCostCentre')   <= 40))
    AND ((data ->> 'defaultProfitCentre') IS NULL OR (btrim(data ->> 'defaultProfitCentre') <> '' AND length(data ->> 'defaultProfitCentre') <= 40))
    AND ((data ->> 'defaultSegment')      IS NULL OR (btrim(data ->> 'defaultSegment')      <> '' AND length(data ->> 'defaultSegment')      <= 40))
  )
);
