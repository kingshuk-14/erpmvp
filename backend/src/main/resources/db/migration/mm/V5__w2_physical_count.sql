-- Wave W2 Materials: shape check and index for the physical inventory count (MM-056). ADDITIVE ONLY (the fields live in the jsonb of mm.record). The check is null-safe for every other kind.
-- Rollback: ALTER TABLE mm.record DROP CONSTRAINT physcount_shape; DROP INDEX physcount_plant_ix;
ALTER TABLE mm.record ADD CONSTRAINT physcount_shape CHECK (
  kind <> 'PHYSCOUNT' OR COALESCE(btrim(data ->> 'plant') <> '' AND btrim(data ->> 'storageLocation') <> '' AND (status NOT IN ('COUNTED', 'APPROVED', 'POSTED') OR btrim(COALESCE(data ->> 'countedBy', '')) <> '')
                                  AND (status <> 'APPROVED' OR btrim(COALESCE(data ->> 'approvedBy', '')) <> ''), false)
);
CREATE INDEX physcount_plant_ix ON mm.record ((data ->> 'plant'), (data ->> 'storageLocation')) WHERE kind = 'PHYSCOUNT' AND status IN ('COUNTING', 'COUNTED', 'APPROVED');
