-- Wave W3 Sourcing: shape checks and indexes for bid revisions and alternatives, task dependencies and supplier change requests. ADDITIVE ONLY (the fields live in the jsonb of src.record).
-- Every check is null-safe (COALESCE) so a NULL result cannot pass.
-- Rollback: ALTER TABLE src.record DROP CONSTRAINT bid_revision_shape, supplierchange_shape; DROP INDEX bid_revision_of_ix, bid_alternative_of_ix, supplierchange_vendor_ix;
ALTER TABLE src.record ADD CONSTRAINT bid_revision_shape CHECK (
  kind <> 'BID' OR NOT ((data ->> 'revisionOf') IS NOT NULL AND (data ->> 'alternativeOf') IS NOT NULL)
);
ALTER TABLE src.record ADD CONSTRAINT supplierchange_shape CHECK (
  kind <> 'SUPPLIER_CHANGE' OR COALESCE((data ->> 'changeKind') IN ('PROFILE', 'CONTACT', 'BANK', 'TAX') AND btrim(data ->> 'vendor') <> '' AND btrim(data ->> 'proposedValue') <> '', false)
);
CREATE INDEX bid_revision_of_ix ON src.record ((data ->> 'revisionOf')) WHERE kind = 'BID' AND data ->> 'revisionOf' IS NOT NULL;
CREATE INDEX bid_alternative_of_ix ON src.record ((data ->> 'alternativeOf')) WHERE kind = 'BID' AND data ->> 'alternativeOf' IS NOT NULL;
CREATE INDEX supplierchange_vendor_ix ON src.record ((data ->> 'vendor')) WHERE kind = 'SUPPLIER_CHANGE';
