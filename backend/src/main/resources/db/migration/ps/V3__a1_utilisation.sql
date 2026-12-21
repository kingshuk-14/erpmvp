-- Wave A1 CO-048: utilisation rules (reference kind UTIL_CATEGORY of ps.record). ADDITIVE ONLY: one CHECK constraint; no data ships.
ALTER TABLE ps.record ADD CONSTRAINT utilcategory_shape CHECK (
  kind <> 'ref.UTIL_CATEGORY' OR (
    COALESCE(btrim(data ->> 'name') <> '', false)
    AND COALESCE((data ->> 'utilClass') IN ('BILLABLE', 'NON_BILLABLE', 'BENCH'), false)
    AND COALESCE(btrim(data ->> 'activityPrefix') <> '', false)
  )
);
