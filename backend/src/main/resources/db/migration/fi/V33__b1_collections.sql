-- Wave B1 collections (FI-087): dispute cases, promises to pay and collection activities are documents of fi.record. ADDITIVE ONLY: shape checks for the three new kinds; nothing existing changes.
-- Rollback: ALTER TABLE fi.record DROP CONSTRAINT dispute_shape, DROP CONSTRAINT promise_shape, DROP CONSTRAINT collact_shape;
ALTER TABLE fi.record ADD CONSTRAINT dispute_shape CHECK (
  kind <> 'DISPUTE' OR (
    COALESCE((data ->> 'amount') ~ '^[0-9]{1,15}$' AND (data ->> 'amount')::bigint > 0, false)
    AND COALESCE(btrim(data ->> 'customer') <> '', false)
    AND COALESCE((data ->> 'reason') IN ('PRICE', 'QUANTITY', 'QUALITY', 'DELIVERY', 'DUPLICATE', 'OTHER'), false)
    AND status IN ('OPEN', 'RESOLVED', 'CANCELLED')
    AND (status <> 'RESOLVED' OR COALESCE((data ->> 'outcome') IN ('CUSTOMER_RIGHT', 'CUSTOMER_WRONG', 'SETTLED'), false))
  )
);
ALTER TABLE fi.record ADD CONSTRAINT promise_shape CHECK (
  kind <> 'PROMISE' OR (
    COALESCE((data ->> 'amount') ~ '^[0-9]{1,15}$' AND (data ->> 'amount')::bigint > 0, false)
    AND COALESCE(btrim(data ->> 'customer') <> '', false)
    AND COALESCE((data ->> 'promisedOn') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', false)
    AND status IN ('OPEN', 'KEPT', 'BROKEN')
  )
);
ALTER TABLE fi.record ADD CONSTRAINT collact_shape CHECK (
  kind <> 'COLLACT' OR (
    COALESCE(btrim(data ->> 'customer') <> '', false)
    AND COALESCE((data ->> 'channel') IN ('CALL', 'EMAIL', 'LETTER', 'VISIT', 'OTHER'), false)
    AND COALESCE(btrim(data ->> 'note') <> '', false)
  )
);
