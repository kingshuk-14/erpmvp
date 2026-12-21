-- Wave B2 Sales: shape checks for reason codes, customer price groups and the new pricing-condition fields (value scale, rounding, customer group). ADDITIVE ONLY.
-- Rollback: ALTER TABLE sd.record DROP CONSTRAINT sdreason_shape, customergroup_shape, condition_b2_shape; DROP INDEX condition_active_type_idx;
ALTER TABLE sd.record ADD CONSTRAINT sdreason_shape CHECK (
  kind <> 'ref.SD_REASON' OR (COALESCE(btrim(data ->> 'name') <> '', false) AND (data ->> 'reasonKind') IN ('CANCELLATION', 'BILLING_BLOCK', 'DELIVERY_BLOCK'))
);
ALTER TABLE sd.record ADD CONSTRAINT customergroup_shape CHECK (kind <> 'ref.SD_CUSTOMER_GROUP' OR COALESCE(btrim(data ->> 'group') <> '', false));
ALTER TABLE sd.record ADD CONSTRAINT condition_b2_shape CHECK (
  kind <> 'CONDITION' OR (
    COALESCE((data ->> 'minValue') IS NULL OR (data ->> 'minValue') ~ '^[0-9]+$', false)
    AND COALESCE((data ->> 'roundTo') IS NULL OR (data ->> 'roundTo') ~ '^[0-9]+$', false))
);
CREATE INDEX condition_active_type_idx ON sd.record ((data ->> 'conditionType')) WHERE kind = 'CONDITION' AND status = 'ACTIVE';
