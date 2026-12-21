-- Wave W2 Materials (second slice): shape checks and unique keys for plant data limits, the batch master and order schedule lines. ADDITIVE ONLY (the fields live in the jsonb of mm.record). Every check is null-safe for other kinds.
-- Rollback: ALTER TABLE mm.record DROP CONSTRAINT matplant_w2_shape, batchmaster_shape, poschedule_shape; DROP INDEX batchmaster_uq, poschedule_po_uq, batchmaster_material_ix;
ALTER TABLE mm.record ADD CONSTRAINT matplant_w2_shape CHECK (
  kind <> 'MATPLANT' OR COALESCE((data ->> 'mrpType') IS NULL OR (data ->> 'mrpType') IN ('NONE', 'REORDER_POINT', 'MRP'), false)
  AND COALESCE((data ->> 'procurementType') IS NULL OR (data ->> 'procurementType') IN ('BUY', 'MAKE', 'BOTH'), false)
  AND COALESCE((data ->> 'abcIndicator') IS NULL OR (data ->> 'abcIndicator') IN ('A', 'B', 'C'), false)
  AND COALESCE((data ->> 'minStock') IS NULL OR (data ->> 'maxStock') IS NULL OR ((data ->> 'minStock') ~ '^[0-9]+$' AND (data ->> 'maxStock') ~ '^[0-9]+$' AND (data ->> 'minStock')::bigint <= (data ->> 'maxStock')::bigint), false)
);
ALTER TABLE mm.record ADD CONSTRAINT batchmaster_shape CHECK (
  kind <> 'BATCH_MASTER' OR COALESCE(btrim(data ->> 'material') <> '' AND btrim(data ->> 'plant') <> '' AND btrim(data ->> 'batch') <> '' AND ((data ->> 'expiryDate') IS NULL OR (data ->> 'expiryDate') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'), false)
);
CREATE UNIQUE INDEX batchmaster_uq ON mm.record ((data ->> 'material'), (data ->> 'plant'), (data ->> 'batch')) WHERE kind = 'BATCH_MASTER';
CREATE INDEX batchmaster_material_ix ON mm.record ((data ->> 'material')) WHERE kind = 'BATCH_MASTER' AND status = 'UNRESTRICTED';
ALTER TABLE mm.record ADD CONSTRAINT poschedule_shape CHECK (kind <> 'PO_SCHEDULE' OR COALESCE(btrim(data ->> 'po') <> '', false));
CREATE UNIQUE INDEX poschedule_po_uq ON mm.record ((data ->> 'po')) WHERE kind = 'PO_SCHEDULE' AND status <> 'CANCELLED';
