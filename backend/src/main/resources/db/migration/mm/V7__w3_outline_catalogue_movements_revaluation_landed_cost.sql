-- Wave W3 Materials: shape checks and indexes for outline agreements, movement types, catalogue movements, revaluation and landed cost. ADDITIVE ONLY (checks and indexes; the fields live in the jsonb of mm.record).
-- Every check is null-safe (COALESCE) so a NULL result cannot pass.
-- Rollback: ALTER TABLE mm.record DROP CONSTRAINT grirload_shape, outline_shape, movementtype_shape, catmove_shape, reval_shape, landed_shape; DROP INDEX po_outline_ix, outline_vendor_ix, catmove_type_ix, landed_gr_ix;
ALTER TABLE mm.record ADD CONSTRAINT outline_shape CHECK (
  kind <> 'OUTLINE_AGREEMENT' OR COALESCE((data ->> 'agreementKind') IN ('VALUE', 'QUANTITY') AND (data ->> 'validFrom') <= (data ->> 'validTo'), false)
);
ALTER TABLE mm.record ADD CONSTRAINT movementtype_shape CHECK (
  kind <> 'ref.MOVEMENT_TYPE' OR COALESCE((data ->> 'direction') IN ('RECEIPT', 'ISSUE', 'TRANSFER') AND COALESCE(data ->> 'approvalAbove', '0') ~ '^[0-9]+$', false)
);
ALTER TABLE mm.record ADD CONSTRAINT catmove_shape CHECK (
  kind <> 'CAT_MOVEMENT' OR COALESCE(btrim(data ->> 'movementType') <> '' AND btrim(data ->> 'plant') <> '', false)
);
ALTER TABLE mm.record ADD CONSTRAINT reval_shape CHECK (
  kind <> 'REVALUATION' OR COALESCE((data ->> 'mode') IN ('PRICE', 'PROVISION'), false)
);
ALTER TABLE mm.record ADD CONSTRAINT landed_shape CHECK (
  kind <> 'RECEIPT_COST' OR COALESCE((data ->> 'allocation') IN ('VALUE', 'QUANTITY') AND btrim(data ->> 'goodsReceipt') <> '', false)
);
CREATE INDEX po_outline_ix ON mm.record ((data ->> 'outlineAgreement')) WHERE kind = 'PO' AND data ->> 'outlineAgreement' IS NOT NULL;
CREATE INDEX outline_vendor_ix ON mm.record ((data ->> 'vendor')) WHERE kind = 'OUTLINE_AGREEMENT';
CREATE INDEX catmove_type_ix ON mm.record ((data ->> 'movementType')) WHERE kind = 'CAT_MOVEMENT';
CREATE INDEX landed_gr_ix ON mm.record ((data ->> 'goodsReceipt')) WHERE kind = 'RECEIPT_COST';
ALTER TABLE mm.record ADD CONSTRAINT grirload_shape CHECK (
  kind <> 'OPEN_GRIR_LOAD' OR COALESCE(btrim(company_code) <> '' AND amount >= 0, false)
);
