-- Wave A2 revenue recognition (A-1301): revenue contracts (performance obligations) and results analysis runs. ADDITIVE ONLY: CHECK constraints and a unique index on ps.record.
-- A posted run must carry its postings, and a company can have ONE posted (not reversed) run at a time: the next run reverses the previous one before it posts.
-- Rollback: ALTER TABLE ps.record DROP CONSTRAINT revcontract_shape, rarun_shape; DROP INDEX ps.rarun_one_posted;
ALTER TABLE ps.record ADD CONSTRAINT revcontract_shape CHECK (
  kind <> 'REVCONTRACT' OR (
    status IN ('DRAFT', 'ACTIVE', 'COMPLETED', 'CANCELLED')
    AND (data ->> 'method') IN ('POINT_IN_TIME', 'COST_TO_COST', 'INPUT_HOURS', 'MILESTONE', 'RATABLE')
    AND COALESCE((data ->> 'transactionPrice') ~ '^[0-9]+$' AND (data ->> 'transactionPrice')::numeric > 0, false)
  )
);
ALTER TABLE ps.record ADD CONSTRAINT rarun_shape CHECK (
  kind <> 'RARUN' OR (
    status IN ('DRAFT', 'CALCULATED', 'POSTED', 'REVERSED', 'CANCELLED')
    AND (status NOT IN ('POSTED', 'REVERSED') OR (data -> 'postings') IS NOT NULL)
  )
);
CREATE UNIQUE INDEX rarun_one_posted ON ps.record (company_code) WHERE kind = 'RARUN' AND status = 'POSTED';
