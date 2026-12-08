-- Wave 8 integration: WP-16 added the delivery state NOT_CONFIGURED for a tax-service request whose installed adapter is a placeholder (nothing connected), but the V8 CHECK
-- only allowed NOT_TRANSMITTED, SENT and FAILED, so recording such a request failed on PostgreSQL (the in-memory tests did not see it). Widen the CHECK; nothing else changes.
-- ADDITIVE in effect: every row that satisfied the old constraint satisfies the new one. Rollback: re-create the V8 constraint after no TAXREQ row has delivery NOT_CONFIGURED.
ALTER TABLE fi.record DROP CONSTRAINT taxreq_delivery;
ALTER TABLE fi.record ADD CONSTRAINT taxreq_delivery CHECK (
  kind <> 'TAXREQ' OR (data ->> 'delivery') IN ('NOT_TRANSMITTED', 'NOT_CONFIGURED', 'SENT', 'FAILED')
);
