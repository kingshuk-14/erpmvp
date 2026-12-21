-- Wave B1 change of a posted entry (FI-029): a change document (kind ENTRYCHANGE) names an entry, one of two fields and a new value; the journal entry itself (lines, amounts, hash) is not touched.
-- Rollback: ALTER TABLE fi.record DROP CONSTRAINT entrychange_shape;
ALTER TABLE fi.record ADD CONSTRAINT entrychange_shape CHECK (
  kind <> 'ENTRYCHANGE' OR (
    COALESCE(btrim(data ->> 'entryNumber') <> '', false)
    AND COALESCE((data ->> 'field') IN ('NARRATION', 'REFERENCE'), false)
    AND COALESCE(length(data ->> 'newValue') <= 240, false)
  )
);
