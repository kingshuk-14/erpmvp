-- Wave B2 Purchasing (gap rows MM-xxx of wave B1). ADDITIVE ONLY: CHECK constraints and indexes on mm.record; no column changes (fields live in jsonb).
-- Rollback: ALTER TABLE mm.record DROP CONSTRAINT sourcelist_shape, tolkey_shape, authlimit_shape, releaserule_shape; DROP INDEX mm.record_sourcelist_material, mm.record_po_vendor_open, mm.record_b2doc_po;
ALTER TABLE mm.record ADD CONSTRAINT sourcelist_shape CHECK (kind <> 'ref.SOURCE_LIST' OR COALESCE(
  (data ->> 'usage') IN ('ALLOWED', 'FIXED', 'BLOCKED') AND (data ->> 'validTo') >= (data ->> 'validFrom')
  AND ((data ->> 'quotaBp') IS NULL OR ((data ->> 'quotaBp') ~ '^[0-9]+$' AND (data ->> 'quotaBp')::numeric <= 10000)), false));
ALTER TABLE mm.record ADD CONSTRAINT tolkey_shape CHECK (kind <> 'ref.TOLERANCE_KEY' OR COALESCE(
  (data ->> 'keyType') IN ('PRICE_BP', 'PRICE_ABS', 'QTY_BP') AND (data ->> 'softLimit') ~ '^[0-9]+$' AND (data ->> 'hardLimit') ~ '^[0-9]+$'
  AND (data ->> 'softLimit')::numeric <= (data ->> 'hardLimit')::numeric, false));
ALTER TABLE mm.record ADD CONSTRAINT authlimit_shape CHECK (kind <> 'ref.AUTH_LIMIT' OR COALESCE((data ->> 'maxAmount') ~ '^[0-9]+$' AND (data ->> 'docKind') IN ('PR', 'PO', 'IV') AND btrim(data ->> 'user') <> '', false));
ALTER TABLE mm.record ADD CONSTRAINT releaserule_shape CHECK (kind <> 'ref.RELEASE_RULE' OR COALESCE((data ->> 'docKind') IN ('PR', 'PO') AND btrim(data ->> 'approvers') <> '', false));
CREATE INDEX record_sourcelist_material ON mm.record ((data ->> 'material')) WHERE kind = 'ref.SOURCE_LIST';
CREATE INDEX record_po_vendor_open ON mm.record ((data ->> 'vendor')) WHERE kind = 'PO' AND status IN ('RELEASED', 'PARTIALLY_RECEIVED');
CREATE INDEX record_b2doc_po ON mm.record ((data ->> 'po')) WHERE kind IN ('SES', 'POCONF', 'INVPLAN');
