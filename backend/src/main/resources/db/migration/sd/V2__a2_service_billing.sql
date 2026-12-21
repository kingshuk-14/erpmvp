-- Wave A2 service billing and memo requests (A-1301). ADDITIVE ONLY: CHECK constraints and indexes on sd.record for the new kinds; no data, no column changes.
-- BILLSRC rows are the claims on billed sources: (kind, number) is already unique, so a source key can be on one invoice only, enforced by the database.
-- Rollback: ALTER TABLE sd.record DROP CONSTRAINT billsrc_shape, svcinv_shape, billreq_shape; DROP INDEX sd.record_svcinv_order, sd.record_billreq_ref, sd.record_billsrc_invoice.
ALTER TABLE sd.record ADD CONSTRAINT billsrc_shape CHECK (
  kind <> 'BILLSRC' OR (status IN ('HELD', 'BILLED', 'RELEASED') AND length(number) <= 200)
);
ALTER TABLE sd.record ADD CONSTRAINT svcinv_shape CHECK (
  kind <> 'SVCINV' OR (status IN ('DRAFT', 'POSTED', 'CANCELLED') AND (status <> 'POSTED' OR (data ->> 'fiNumber') IS NOT NULL))
);
ALTER TABLE sd.record ADD CONSTRAINT billreq_shape CHECK (
  kind <> 'BILLREQ' OR (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RELEASED', 'CANCELLED')
    AND (data ->> 'requestType') IN ('CREDIT', 'DEBIT') AND (status <> 'RELEASED' OR (data ->> 'fiNumber') IS NOT NULL))
);
CREATE INDEX record_svcinv_order ON sd.record ((data ->> 'salesOrder')) WHERE kind = 'SVCINV';
CREATE INDEX record_billreq_ref ON sd.record ((data ->> 'refNumber')) WHERE kind = 'BILLREQ';
CREATE INDEX record_billsrc_invoice ON sd.record ((data ->> 'invoice')) WHERE kind = 'BILLSRC';
