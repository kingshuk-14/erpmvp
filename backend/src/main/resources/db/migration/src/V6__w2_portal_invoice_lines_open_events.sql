-- Wave W2 Sourcing (second slice): shape checks for portal invoices with lines and credit memos, and open events. ADDITIVE ONLY (the fields live in the jsonb of src.record). Null-safe for other kinds.
-- Rollback: ALTER TABLE src.record DROP CONSTRAINT portalinv_w2_shape, rfq_public_shape; DROP INDEX portalinv_number_ix;
ALTER TABLE src.record ADD CONSTRAINT portalinv_w2_shape CHECK (
  kind <> 'PORTALINV' OR COALESCE(((data ->> 'docKind') IS NULL OR (data ->> 'docKind') IN ('INVOICE', 'CREDIT_MEMO')) AND ((data ->> 'docKind') IS DISTINCT FROM 'CREDIT_MEMO' OR btrim(COALESCE(data ->> 'creditFor', '')) <> ''), false)
);
ALTER TABLE src.record ADD CONSTRAINT rfq_public_shape CHECK (kind <> 'RFQ' OR COALESCE((data ->> 'publicEvent') IS NULL OR (data ->> 'publicEvent') IN ('true', 'false'), false));
CREATE INDEX portalinv_number_ix ON src.record ((data ->> 'vendor'), (data ->> 'invoiceNumber')) WHERE kind = 'PORTALINV';
