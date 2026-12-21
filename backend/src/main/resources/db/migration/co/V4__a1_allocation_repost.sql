-- Wave A1 Controlling (CO-013 reposting, CO-014 statistical key figures, CO-016 cycle options, CO-022 sequences). ADDITIVE ONLY: CHECK constraints on co.record; nothing dropped or rewritten, no data ships.
-- Rollback: drop the named constraints; the previous application version never writes these kinds or fields.

-- CO-016: the cycle basis and the cost element range of an allocation cycle (all new fields optional; a cycle without them is unchanged).
ALTER TABLE co.record ADD CONSTRAINT alloccycle_a1_shape CHECK (
  kind <> 'ALLOCCYCLE' OR (
    ((data ->> 'basis') IS NULL OR (data ->> 'basis') IN ('WEIGHT', 'PERCENT', 'FIXED', 'STAT_KEY'))
    AND ((data ->> 'basis') IS DISTINCT FROM 'STAT_KEY' OR COALESCE(btrim(data ->> 'statKey') <> '', false))
    AND ((data ->> 'elementFrom') IS NULL OR (data ->> 'elementTo') IS NULL OR (data ->> 'elementFrom') <= (data ->> 'elementTo'))
  )
);

-- CO-022: an allocation sequence names its cycles.
ALTER TABLE co.record ADD CONSTRAINT allocsequence_shape CHECK (kind <> 'ref.ALLOC_SEQUENCE' OR (COALESCE(btrim(data ->> 'name') <> '', false) AND COALESCE(btrim(data ->> 'cycles') <> '', false)));

-- CO-013: a cost reposting has a status, a positive amount, a reason, and the statistical flag is YES or NO.
ALTER TABLE co.record ADD CONSTRAINT record_status_corepost CHECK (kind <> 'COREPOST' OR status IN ('DRAFT', 'POSTED', 'REVERSED'));
ALTER TABLE co.record ADD CONSTRAINT corepost_shape CHECK (
  kind <> 'COREPOST' OR (
    COALESCE((data ->> 'amount') ~ '^[1-9][0-9]{0,17}$', false)
    AND COALESCE(btrim(data ->> 'reason') <> '', false)
    AND COALESCE(btrim(data ->> 'fromCostCentre') <> '', false)
    AND COALESCE(btrim(data ->> 'toCostCentre') <> '', false)
    AND ((data ->> 'statistical') IS NULL OR (data ->> 'statistical') IN ('YES', 'NO'))
  )
);

-- CO-014: statistical key figure values have a status and a period.
ALTER TABLE co.record ADD CONSTRAINT record_status_statvalues CHECK (kind <> 'STATVALUES' OR status IN ('DRAFT', 'POSTED', 'REVERSED'));
ALTER TABLE co.record ADD CONSTRAINT statvalues_shape CHECK (
  kind <> 'STATVALUES' OR (
    COALESCE((data ->> 'period') ~ '^[0-9]{4}-(0[1-9]|1[0-2])$', false)
    AND COALESCE(btrim(data ->> 'statKey') <> '', false)
  )
);
