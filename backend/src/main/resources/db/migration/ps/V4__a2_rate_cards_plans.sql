-- Wave A2 billing (A-1301): billing rate cards (reference kind RATE_CARD) and service billing plans. ADDITIVE ONLY: CHECK constraints on ps.record; no data ships.
-- Rollback: ALTER TABLE ps.record DROP CONSTRAINT ratecard_shape, svcplan_shape, billrun_shape;
ALTER TABLE ps.record ADD CONSTRAINT ratecard_shape CHECK (
  kind <> 'ref.RATE_CARD' OR (
    COALESCE((data ->> 'ratePerHour') ~ '^[0-9]+$' AND (data ->> 'ratePerHour')::numeric > 0, false)
    AND COALESCE(btrim(data ->> 'currency') <> '', false)
    AND COALESCE(btrim(data ->> 'validFrom') <> '', false)
    AND (COALESCE(btrim(data ->> 'grade'), '') <> '' OR COALESCE(btrim(data ->> 'consultant'), '') <> '')
  )
);
ALTER TABLE ps.record ADD CONSTRAINT svcplan_shape CHECK (
  kind <> 'SVCPLAN' OR (status IN ('DRAFT', 'ACTIVE', 'CLOSED', 'CANCELLED') AND (data ->> 'mode') IN ('MILESTONE', 'PERIODIC', 'TM'))
);
ALTER TABLE ps.record ADD CONSTRAINT billrun_shape CHECK (
  kind <> 'BILLRUN' OR (status IN ('DRAFT', 'EXECUTED', 'CANCELLED') AND (status <> 'EXECUTED' OR (data -> 'result') IS NOT NULL))
);
-- at most one ACTIVE time and material plan per project
CREATE UNIQUE INDEX svcplan_one_tm_per_project ON ps.record ((data ->> 'project')) WHERE kind = 'SVCPLAN' AND status = 'ACTIVE' AND (data ->> 'mode') = 'TM';
