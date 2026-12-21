-- Wave W4 Plant Maintenance: shape checks for the new documents (task lists, equipment BOMs, measuring points, measurement documents) and lookups for history, where-used and the due-job. ADDITIVE ONLY; all new kinds are empty before the switches are turned on.
-- Rollback: ALTER TABLE pm.record DROP CONSTRAINT w4_measpoint_shape, DROP CONSTRAINT w4_measdoc_shape; DROP INDEX pm_w4_measpoint_name_idx; DROP INDEX pm_w4_measdoc_point_idx; DROP INDEX pm_w4_equipbom_active_idx; DROP INDEX pm_w4_notification_alert_idx; DROP INDEX pm_w4_order_equipment_idx;
ALTER TABLE pm.record ADD CONSTRAINT w4_measpoint_shape CHECK (
  kind <> 'MEASPOINT' OR (COALESCE(btrim(data ->> 'equipment') <> '', false) AND COALESCE(btrim(data ->> 'name') <> '', false) AND COALESCE(data ->> 'pointKind', '') IN ('COUNTER', 'MEASUREMENT'))
);
ALTER TABLE pm.record ADD CONSTRAINT w4_measdoc_shape CHECK (
  kind <> 'MEASDOC' OR (COALESCE(btrim(data ->> 'point') <> '', false) AND data ->> 'reading' IS NOT NULL)
);
CREATE UNIQUE INDEX pm_w4_measpoint_name_idx ON pm.record ((data ->> 'equipment'), lower(data ->> 'name')) WHERE kind = 'MEASPOINT';
CREATE INDEX pm_w4_measdoc_point_idx ON pm.record ((data ->> 'point'), doc_date) WHERE kind = 'MEASDOC';
CREATE UNIQUE INDEX pm_w4_equipbom_active_idx ON pm.record ((data ->> 'equipment')) WHERE kind = 'EQUIPBOM' AND status = 'ACTIVE';
CREATE INDEX pm_w4_notification_alert_idx ON pm.record ((data ->> 'alertKey')) WHERE kind = 'NOTIFICATION' AND data ->> 'alertKey' IS NOT NULL;
CREATE INDEX pm_w4_order_equipment_idx ON pm.record ((data ->> 'equipment'), status) WHERE kind = 'MAINTORDER';
