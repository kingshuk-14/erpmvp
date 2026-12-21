-- Wave W4 Warehouse Management: shape checks for the new documents and reference data, and lookups for loading doors, transfer requirements and bins marked for a recount. ADDITIVE ONLY; the new kinds are empty until their switches are on.
-- Rollback: ALTER TABLE wm.record DROP CONSTRAINT w4_loading_shape, DROP CONSTRAINT w4_transfer_req_shape, DROP CONSTRAINT w4_warehouse_shape, DROP CONSTRAINT w4_dock_shape; DROP INDEX wm_w4_loading_door_idx; DROP INDEX wm_w4_loading_ref_idx; DROP INDEX wm_w4_treq_open_idx; DROP INDEX wm_w4_bin_recount_idx;
ALTER TABLE wm.record ADD CONSTRAINT w4_loading_shape CHECK (
  kind <> 'LOADING' OR (COALESCE(btrim(data ->> 'plant') <> '', false) AND COALESCE(btrim(data ->> 'storageLocation') <> '', false) AND COALESCE(btrim(data ->> 'reference') <> '', false))
);
ALTER TABLE wm.record ADD CONSTRAINT w4_transfer_req_shape CHECK (
  kind <> 'TRANSFER_REQ' OR (COALESCE(btrim(data ->> 'plant') <> '', false) AND COALESCE(btrim(data ->> 'storageLocation') <> '', false) AND COALESCE(btrim(data ->> 'material') <> '', false))
);
ALTER TABLE wm.record ADD CONSTRAINT w4_warehouse_shape CHECK (
  kind <> 'ref.WAREHOUSE' OR (COALESCE(btrim(data ->> 'plant') <> '', false) AND COALESCE(btrim(data ->> 'storageLocations') <> '', false))
);
ALTER TABLE wm.record ADD CONSTRAINT w4_dock_shape CHECK (
  kind <> 'ref.DOCK' OR COALESCE(data ->> 'dockKind', '') IN ('DOOR', 'STAGING')
);
CREATE INDEX wm_w4_loading_door_idx ON wm.record ((data ->> 'door'), (data ->> 'plannedAt')) WHERE kind = 'LOADING' AND status IN ('PLANNED', 'LOADING');
CREATE INDEX wm_w4_loading_ref_idx ON wm.record ((data ->> 'reference')) WHERE kind = 'LOADING';
CREATE INDEX wm_w4_treq_open_idx ON wm.record ((data ->> 'plant'), (data ->> 'storageLocation')) WHERE kind = 'TRANSFER_REQ' AND status IN ('OPEN', 'PLANNED');
CREATE INDEX wm_w4_bin_recount_idx ON wm.record ((data ->> 'loc')) WHERE kind = 'BIN' AND data ->> 'recountRequested' = 'true';
