-- Wave A1 FI-025 and FI-026: recurring entries, accruals and deferrals. ADDITIVE ONLY: CHECK constraints on fi.record for the new optional fields of the accrual template and for the posting record of a run.
-- A template without any of the new fields is unchanged. Rollback: drop the two named constraints.
ALTER TABLE fi.record ADD CONSTRAINT accrualtemplate_a1_shape CHECK (
  kind <> 'ref.ACCRUAL_TEMPLATE' OR (
    ((data ->> 'interval') IS NULL OR (data ->> 'interval') IN ('MONTHLY', 'QUARTERLY', 'HALF_YEARLY', 'YEARLY'))
    AND ((data ->> 'firstPeriod') IS NULL OR (data ->> 'firstPeriod') ~ '^[0-9]{4}-(0[1-9]|1[0-2])$')
    AND ((data ->> 'lastPeriod') IS NULL OR (data ->> 'lastPeriod') ~ '^[0-9]{4}-(0[1-9]|1[0-2])$')
    AND ((data ->> 'firstPeriod') IS NULL OR (data ->> 'lastPeriod') IS NULL OR (data ->> 'lastPeriod') >= (data ->> 'firstPeriod'))
    AND ((data ->> 'method') IS NULL OR (data ->> 'method') IN ('FIXED', 'PERCENT_OF_ACCOUNT', 'SPREAD'))
    AND ((data ->> 'method') IS DISTINCT FROM 'PERCENT_OF_ACCOUNT' OR (COALESCE((data ->> 'basisAccount') ~ '^[1-5][0-9]{5}$', false) AND COALESCE((data ->> 'percentBp') ~ '^[1-9][0-9]{0,5}$', false)))
    AND ((data ->> 'method') IS DISTINCT FROM 'SPREAD' OR (COALESCE((data ->> 'totalAmount') ~ '^[1-9][0-9]{0,17}$', false) AND (data ->> 'firstPeriod') IS NOT NULL AND (data ->> 'lastPeriod') IS NOT NULL))
  )
);
-- The record of one template posted for one period (number = template-period), which is what makes a rerun harmless.
ALTER TABLE fi.record ADD CONSTRAINT accrualposting_shape CHECK (
  kind <> 'ACCRUAL_POSTING' OR (
    status = 'ACTIVE'
    AND COALESCE((data ->> 'period') ~ '^[0-9]{4}-(0[1-9]|1[0-2])$', false)
    AND COALESCE(btrim(data ->> 'template') <> '', false)
    AND COALESCE(btrim(data ->> 'entry') <> '', false)
  )
);
