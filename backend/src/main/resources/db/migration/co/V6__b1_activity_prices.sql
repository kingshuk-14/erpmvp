-- Wave B1 Controlling (CO-015 activity types and prices, CO-019 consumption, CO-009 cost element groups, CO-063 report definitions). ADDITIVE ONLY: CHECK constraints and an index on co.record.
-- Rollback: ALTER TABLE co.record DROP CONSTRAINT activitytype_shape, actusage_shape, cegroup_shape, reportdef_shape; DROP INDEX co.actusage_source_idx;
ALTER TABLE co.record ADD CONSTRAINT activitytype_shape CHECK (
  kind <> 'ref.ACTIVITY_TYPE' OR (
    COALESCE((data ->> 'method') IN ('MANUAL', 'PLAN'), false)
    AND COALESCE(btrim(data ->> 'activityType') <> '' AND btrim(data ->> 'costCentre') <> '', false)
    AND ((data ->> 'method') <> 'MANUAL' OR COALESCE((data ->> 'pricePerHour') ~ '^[0-9]+$' AND (data ->> 'pricePerHour')::numeric > 0, false))
    AND ((data ->> 'method') <> 'PLAN' OR COALESCE((data ->> 'planHours') ~ '^[0-9]+$' AND (data ->> 'planHours')::numeric > 0 AND (data ->> 'planYear') ~ '^[0-9]{4}$', false))
  )
);
ALTER TABLE co.record ADD CONSTRAINT actusage_shape CHECK (
  kind <> 'ACTUSAGE' OR (status IN ('POSTED', 'REVERSED') AND COALESCE((data ->> 'qtyMilli') ~ '^-?[0-9]+$' AND btrim(data ->> 'source') <> '', false))
);
ALTER TABLE co.record ADD CONSTRAINT cegroup_shape CHECK (kind <> 'ref.CE_GROUP' OR COALESCE(btrim(data ->> 'members') <> '', false));
ALTER TABLE co.record ADD CONSTRAINT reportdef_shape CHECK (kind <> 'ref.CO_REPORT_DEF' OR COALESCE(btrim(data ->> 'groups') <> '', false));
CREATE INDEX actusage_source_idx ON co.record ((data ->> 'source')) WHERE kind = 'ACTUSAGE';
