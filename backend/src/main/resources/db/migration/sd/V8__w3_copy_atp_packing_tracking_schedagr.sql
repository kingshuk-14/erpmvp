-- Wave W3 Sales: shape checks and indexes for copy control, checking groups, packing, material tracking and scheduling agreements. ADDITIVE ONLY (checks and indexes; the fields live in the jsonb of sd.record).
-- Every check is null-safe (COALESCE) so a NULL result cannot pass.
-- Rollback: ALTER TABLE sd.record DROP CONSTRAINT downpayment_shape, copycontrol_shape, checkgroup_shape, packaging_shape, packing_shape, schedagr_shape; DROP INDEX downpayment_order_ix, packing_delivery_ix, schedagr_customer_ix, order_copied_from_ix;
ALTER TABLE sd.record ADD CONSTRAINT copycontrol_shape CHECK (
  kind <> 'ref.COPY_CONTROL' OR COALESCE((data ->> 'sourceKind') IN ('QUOTATION', 'ORDER', 'SCHED_AGREEMENT') AND (data ->> 'targetKind') IN ('QUOTATION', 'ORDER') AND number = (data ->> 'sourceKind') || '-' || (data ->> 'targetKind'), false)
);
ALTER TABLE sd.record ADD CONSTRAINT checkgroup_shape CHECK (
  kind <> 'ref.CHECK_GROUP' OR COALESCE((data ->> 'scope') IN ('NONE', 'STOCK', 'STOCK_SUPPLY', 'FULL') AND COALESCE(data ->> 'leadDays', '0') ~ '^[0-9]+$', false)
);
ALTER TABLE sd.record ADD CONSTRAINT packaging_shape CHECK (
  kind <> 'ref.PACKAGING_MATERIAL' OR COALESCE((data ->> 'tareG') ~ '^[0-9]+$' AND COALESCE(data ->> 'maxGrossG', '0') ~ '^[0-9]+$', false)
);
ALTER TABLE sd.record ADD CONSTRAINT packing_shape CHECK (kind <> 'PACKING' OR COALESCE(btrim(data ->> 'delivery') <> '', false));
ALTER TABLE sd.record ADD CONSTRAINT schedagr_shape CHECK (kind <> 'SCHED_AGREEMENT' OR COALESCE((data ->> 'validFrom') <= (data ->> 'validTo') AND btrim(data ->> 'customer') <> '', false));
CREATE INDEX packing_delivery_ix ON sd.record ((data ->> 'delivery')) WHERE kind = 'PACKING';
CREATE INDEX schedagr_customer_ix ON sd.record ((data ->> 'customer')) WHERE kind = 'SCHED_AGREEMENT';
CREATE INDEX order_copied_from_ix ON sd.record ((data ->> 'copiedFrom')) WHERE kind IN ('QUOTATION', 'ORDER') AND data ->> 'copiedFrom' IS NOT NULL;
ALTER TABLE sd.record ADD CONSTRAINT downpayment_shape CHECK (kind <> 'DOWN_PAYMENT' OR COALESCE(amount > 0 AND btrim(data ->> 'order') <> '', false));
CREATE INDEX downpayment_order_ix ON sd.record ((data ->> 'order')) WHERE kind = 'DOWN_PAYMENT';
