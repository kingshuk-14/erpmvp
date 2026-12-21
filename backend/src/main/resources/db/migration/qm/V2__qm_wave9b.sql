-- Module qm, wave 9b (additive only; no column or constraint of V1 is changed).
-- New document kinds: SAMPLETABLE (sample-size table), DYNMOD (dynamic modification rule set), SKIPLOT (skipped receipt log), SUPCLAIM (supplier claim). They live in qm.record like every qm document;
-- this migration adds the lookup indexes of the supplier-aware inspection rules and the integrity checks that belong to the new kinds.

-- Lookups: lots and skipped receipts by supplier and material (dynamic modification counts receipts skipped since the last inspected one), lots by source document, claims by report.
CREATE INDEX IF NOT EXISTS record_data_supplier_material ON qm.record ((data ->> 'supplier'), (data ->> 'material')) WHERE kind IN ('INSPLOT', 'SKIPLOT');
CREATE INDEX IF NOT EXISTS record_data_reference ON qm.record ((data ->> 'reference')) WHERE kind = 'INSPLOT';
CREATE INDEX IF NOT EXISTS record_data_ncr ON qm.record ((data ->> 'ncr')) WHERE kind = 'SUPCLAIM';

-- The status sets of the new kinds (a status outside the set is a bug, not data).
ALTER TABLE qm.record ADD CONSTRAINT record_status_wave9b CHECK (
  CASE kind
    WHEN 'SAMPLETABLE' THEN status IN ('DRAFT', 'ACTIVE', 'INACTIVE')
    WHEN 'DYNMOD'      THEN status IN ('DRAFT', 'ACTIVE', 'INACTIVE')
    WHEN 'SKIPLOT'     THEN status = 'RECORDED'
    WHEN 'SUPCLAIM'    THEN status IN ('DRAFT', 'SUBMITTED', 'SETTLED', 'DECLINED', 'CANCELLED')
    ELSE TRUE
  END);

-- A skipped receipt names its goods receipt, material and the rule set that allowed the skip; a supplier claim names its report and never carries a negative amount.
ALTER TABLE qm.record ADD CONSTRAINT record_skiplot_keys CHECK (kind <> 'SKIPLOT' OR (data ? 'reference' AND data ? 'material' AND data ? 'rule'));
ALTER TABLE qm.record ADD CONSTRAINT record_supclaim_keys CHECK (kind <> 'SUPCLAIM' OR (data ? 'ncr' AND amount >= 0));
