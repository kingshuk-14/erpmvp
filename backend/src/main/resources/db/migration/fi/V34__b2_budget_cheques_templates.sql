-- Wave B2 Finance (FI-136 G/L budget, FI-098 cheque register, FI-032 journal templates). ADDITIVE ONLY: shape checks for the new kinds and the rule that a cheque number of a lot is never used twice.
-- Rollback: drop the constraints and the index named below.
ALTER TABLE fi.record ADD CONSTRAINT glbudget_shape CHECK (
  kind <> 'ref.GL_BUDGET' OR (
    COALESCE((data ->> 'year') ~ '^[0-9]{4}$', false)
    AND COALESCE(btrim(data ->> 'account') <> '', false)
    AND COALESCE(btrim(data ->> 'companyCode') <> '', false)
  )
);
ALTER TABLE fi.record ADD CONSTRAINT chequelot_shape CHECK (
  kind <> 'ref.CHEQUE_LOT' OR (
    COALESCE((data ->> 'firstNumber') ~ '^[0-9]{1,12}$' AND (data ->> 'lastNumber') ~ '^[0-9]{1,12}$' AND (data ->> 'firstNumber')::bigint > 0 AND (data ->> 'lastNumber')::bigint >= (data ->> 'firstNumber')::bigint, false)
    AND COALESCE(btrim(data ->> 'bankAccount') <> '', false)
  )
);
ALTER TABLE fi.record ADD CONSTRAINT cheque_shape CHECK (
  kind <> 'CHEQUE' OR (
    status IN ('ISSUED', 'PRESENTED', 'VOID', 'STALE')
    AND COALESCE((data ->> 'amount') ~ '^[0-9]{1,15}$' AND (data ->> 'amount')::bigint > 0, false)
    AND COALESCE((data ->> 'serial') ~ '^[0-9]{1,12}$', false)
    AND COALESCE(btrim(data ->> 'lot') <> '', false)
  )
);
CREATE UNIQUE INDEX cheque_lot_serial_uq ON fi.record ((data ->> 'lot'), (data ->> 'serial')) WHERE kind = 'CHEQUE';
ALTER TABLE fi.record ADD CONSTRAINT journaltemplate_shape CHECK (kind <> 'JOURNALTEMPLATE' OR (status IN ('ACTIVE', 'INACTIVE') AND COALESCE(btrim(data ->> 'name') <> '', false)));
