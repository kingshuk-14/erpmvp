-- Wave B1 Project System (PS-059 forecast, PS-025/CO-019/CO-049 allocation, PS-057 period run). ADDITIVE ONLY: CHECK constraints and indexes on ps.record.
-- Rollback: ALTER TABLE ps.record DROP CONSTRAINT psforecast_shape, psactalloc_shape, overheadrate_shape, pspartner_shape; DROP INDEX ps.psforecast_one_active, ps.pscost_allocation_idx;
ALTER TABLE ps.record ADD CONSTRAINT psforecast_shape CHECK (kind <> 'PSFORECAST' OR status IN ('DRAFT', 'ACTIVE', 'SUPERSEDED'));
-- one ACTIVE forecast per project: activating a new one supersedes the old one in the same transaction
CREATE UNIQUE INDEX psforecast_one_active ON ps.record ((data ->> 'project')) WHERE kind = 'PSFORECAST' AND status = 'ACTIVE';
ALTER TABLE ps.record ADD CONSTRAINT psactalloc_shape CHECK (
  kind <> 'PSACTALLOC' OR (
    status IN ('DRAFT', 'EXECUTED', 'REVERSED')
    AND (data ->> 'allocKind') IN ('ACTIVITY', 'OVERHEAD')
    AND ((data ->> 'period') ~ '^[0-9]{4}-(0[1-9]|1[0-2])$')
    AND (status = 'DRAFT' OR (data -> 'lines') IS NOT NULL)
  )
);
ALTER TABLE ps.record ADD CONSTRAINT overheadrate_shape CHECK (kind <> 'ref.PS_OVERHEAD_RATE' OR COALESCE((data ->> 'rateBp') ~ '^[0-9]+$' AND (data ->> 'rateBp')::numeric > 0 AND btrim(data ->> 'costElement') <> '', false));
ALTER TABLE ps.record ADD CONSTRAINT pspartner_shape CHECK (kind <> 'PSPARTNER' OR (status IN ('ACTIVE', 'ENDED') AND COALESCE(btrim(data ->> 'name') <> '', false)));
CREATE INDEX pscost_allocation_idx ON ps.record ((data ->> 'allocation')) WHERE kind = 'PSCOST' AND (data ->> 'allocation') IS NOT NULL;
