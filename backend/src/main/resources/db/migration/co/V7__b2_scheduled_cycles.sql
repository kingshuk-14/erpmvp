-- Wave B2 Controlling (CO-080 scheduled allocation): shape check for the scheduled-cycle reference kind and an index for the job's "run exists?" question. ADDITIVE ONLY.
-- Rollback: ALTER TABLE co.record DROP CONSTRAINT scheduledcycle_shape; DROP INDEX allocrun_cycle_period_idx;
ALTER TABLE co.record ADD CONSTRAINT scheduledcycle_shape CHECK (
  kind <> 'ref.CO_SCHEDULED_CYCLE' OR (COALESCE(btrim(data ->> 'companyCode') <> '', false) AND COALESCE(btrim(data ->> 'cycle') <> '', false))
);
CREATE INDEX allocrun_cycle_period_idx ON co.record ((data ->> 'cycle'), (data ->> 'period')) WHERE kind = 'ALLOCRUN';
