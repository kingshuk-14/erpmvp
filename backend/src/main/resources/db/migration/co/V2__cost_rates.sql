-- Cost rates per employee grade (WP-04, CR-04): the reference kind ref.COST_RATE in co.record. This migration ships NO data: no grade and no rate (every value is entered by the customer).
-- It adds database guarantees for the rate rows and an index for the lookup by grade. Additive only: no column is dropped or renamed.
CREATE INDEX record_cost_rate_grade ON co.record (upper(data ->> 'grade')) WHERE kind = 'ref.COST_RATE';

-- (A missing key makes a regular-expression test NULL, which a CHECK would accept, hence the COALESCE: a missing key is refused.)
-- A cost rate carries a whole, non-negative cost per hour in minor units, an optional whole non-negative bill rate, a currency, a grade, and a valid-from date; a valid-to date may not precede it.
ALTER TABLE co.record ADD CONSTRAINT cost_rate_shape CHECK (
  kind <> 'ref.COST_RATE' OR (
    COALESCE((data ->> 'costPerHour') ~ '^[0-9]{1,15}$', false)
    AND ((data ->> 'billPerHour') IS NULL OR (data ->> 'billPerHour') ~ '^[0-9]{1,15}$')
    AND COALESCE(btrim(data ->> 'grade') <> '', false)
    AND COALESCE((data ->> 'currency') ~ '^[A-Z]{3}$', false)
    AND COALESCE((data ->> 'validFrom') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', false)
    AND ((data ->> 'validTo') IS NULL OR ((data ->> 'validTo') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' AND (data ->> 'validTo') >= (data ->> 'validFrom')))
  )
);
