-- Wave B1 reversal reason codes (FI-027) and mass reversal (FI-028): one CHECK for the new reference kind REVERSAL_REASON. Reversals themselves are unchanged (fi.journal_entry is not touched).
-- Rollback: ALTER TABLE fi.record DROP CONSTRAINT reversalreason_shape;
ALTER TABLE fi.record ADD CONSTRAINT reversalreason_shape CHECK (
  kind <> 'ref.REVERSAL_REASON' OR (
    COALESCE(btrim(data ->> 'name') <> '' AND length(data ->> 'name') <= 80, false)
    AND ((data ->> 'dateRule') IS NULL OR (data ->> 'dateRule') IN ('ORIGINAL', 'TODAY', 'ANY'))
  )
);
