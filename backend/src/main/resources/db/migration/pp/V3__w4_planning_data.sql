-- Module pp, gap wave 4 (PPQM), additive only: lookup indexes for the new reference kinds (they live in pp.record as kind 'ref.PP_MRPDATA' etc.) and the stock/requirements list.
-- Rollback: DROP INDEX pp.record_data_mrpdata_key, pp.record_data_prodorder_material_plant, pp.record_data_planorder_material_plant;
CREATE INDEX IF NOT EXISTS record_data_mrpdata_key ON pp.record ((data ->> 'plant'), (data ->> 'material')) WHERE kind IN ('ref.PP_MRPDATA', 'ref.PP_PRODVERSION');
CREATE INDEX IF NOT EXISTS record_data_prodorder_material_plant ON pp.record ((data ->> 'plant'), (data ->> 'material')) WHERE kind = 'PRODORDER';
CREATE INDEX IF NOT EXISTS record_data_planorder_material_plant ON pp.record ((data ->> 'plant'), (data ->> 'material')) WHERE kind = 'PLANORDER';
