-- Module qm, gap wave 4 (PPQM), additive only. New document kinds DEFECT and NCRITEM live in qm.record like every qm document.
-- Rollback: DROP INDEX qm.record_data_defect_lot, qm.record_data_item_ncr, qm.record_data_lot_batch; ALTER TABLE qm.record DROP CONSTRAINT record_status_w4, DROP CONSTRAINT record_defect_keys, DROP CONSTRAINT record_ncritem_keys;
CREATE INDEX IF NOT EXISTS record_data_defect_lot ON qm.record ((data ->> 'lot')) WHERE kind = 'DEFECT';
CREATE INDEX IF NOT EXISTS record_data_item_ncr ON qm.record ((data ->> 'ncr')) WHERE kind = 'NCRITEM';
CREATE INDEX IF NOT EXISTS record_data_lot_batch ON qm.record ((data ->> 'batch')) WHERE kind = 'INSPLOT';
ALTER TABLE qm.record ADD CONSTRAINT record_status_w4 CHECK (
  CASE kind
    WHEN 'DEFECT'  THEN status IN ('RECORDED', 'CANCELLED')
    WHEN 'NCRITEM' THEN status IN ('OPEN', 'DONE', 'CANCELLED')
    ELSE TRUE
  END);
ALTER TABLE qm.record ADD CONSTRAINT record_defect_keys CHECK (kind <> 'DEFECT' OR (data ? 'lot' AND data ? 'defectCode' AND data ? 'defectClass'));
ALTER TABLE qm.record ADD CONSTRAINT record_ncritem_keys CHECK (kind <> 'NCRITEM' OR (data ? 'ncr' AND data ? 'itemType' AND data ? 'text'));
