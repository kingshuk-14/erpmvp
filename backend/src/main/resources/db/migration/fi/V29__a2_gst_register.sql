-- Wave A2 GST register (A-1303): the tax register is written by the engine when a document is posted (kind GSTREG in fi.record: one record per document line and tax component) and read by the
-- ITC workings and the tax liability register. It is APPEND-ONLY apart from voiding: a cancelled document's records go from ACTIVE to VOIDED (with the date and reason), nothing else may change
-- and nothing may be deleted. With tax.gst.enabled off no record is ever written. Phase 2 (e-invoice, e-way bill, returns) will read this data; nothing here transmits anything.
--
-- Rollback (only while no GSTREG record exists):
--   DROP TRIGGER gstreg_guard ON fi.record; DROP FUNCTION fi.gstreg_guard(); DROP INDEX fi.record_gstreg_period; ALTER TABLE fi.record DROP CONSTRAINT gstreg_shape;

ALTER TABLE fi.record ADD CONSTRAINT gstreg_shape CHECK (
  kind <> 'GSTREG' OR (
    status IN ('ACTIVE', 'VOIDED') AND company_code IS NOT NULL AND (data ->> 'period') ~ '^[0-9]{4}-[0-9]{2}$' AND (data ->> 'direction') IN ('OUTPUT', 'INPUT')
    AND (data ->> 'sourceKind') IS NOT NULL AND (data ->> 'sourceNumber') IS NOT NULL AND (data ->> 'tax') ~ '^-?[0-9]{1,18}$' AND (data ->> 'base') ~ '^-?[0-9]{1,18}$'
    AND ((data ->> 'itcStatus') IN ('', 'ELIGIBLE', 'INELIGIBLE', 'BLOCKED'))
  )
);

CREATE INDEX record_gstreg_period ON fi.record (company_code, ((data ->> 'period'))) WHERE kind = 'GSTREG';

CREATE OR REPLACE FUNCTION fi.gstreg_guard() RETURNS trigger AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    IF OLD.kind = 'GSTREG' THEN RAISE EXCEPTION 'The tax register (GSTREG %) cannot be deleted', OLD.number; END IF;
    RETURN OLD;
  END IF;
  IF OLD.kind = 'GSTREG' THEN
    IF NEW.kind <> 'GSTREG' OR NEW.number <> OLD.number OR NEW.company_code IS DISTINCT FROM OLD.company_code OR NEW.amount <> OLD.amount OR NEW.doc_date IS DISTINCT FROM OLD.doc_date
       OR NOT (OLD.status = 'ACTIVE' AND NEW.status = 'VOIDED') OR (NEW.data - 'voidedOn' - 'voidedPeriod' - 'voidReason') <> OLD.data THEN
      RAISE EXCEPTION 'The tax register (GSTREG %) may only be voided, not changed', OLD.number;
    END IF;
  END IF;
  RETURN NEW;
END $$ LANGUAGE plpgsql SET search_path = fi, pg_catalog;
CREATE TRIGGER gstreg_guard BEFORE UPDATE OR DELETE ON fi.record FOR EACH ROW EXECUTE FUNCTION fi.gstreg_guard();
