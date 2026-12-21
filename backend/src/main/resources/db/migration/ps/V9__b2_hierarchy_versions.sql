-- Wave B2 Project System (PS-011 programme hierarchy, PS-010 project versions): shape checks and an index for the children of a project.
-- ADDITIVE ONLY. Rollback: drop the constraints and the index.
ALTER TABLE ps.record ADD CONSTRAINT psversion_shape CHECK (
  kind <> 'PSVERSION' OR (
    status IN ('DRAFT', 'FROZEN')
    AND (data ->> 'versionKind') IN ('SIMULATION', 'PLANNING')
    AND COALESCE(btrim(data ->> 'label') <> '', false)
    AND COALESCE(btrim(data ->> 'project') <> '', false)
  )
);
ALTER TABLE ps.record ADD CONSTRAINT project_not_own_parent CHECK (kind <> 'PROJECT' OR (data ->> 'parentProject') IS NULL OR (data ->> 'parentProject') <> number);
CREATE INDEX project_parent_idx ON ps.record ((data ->> 'parentProject')) WHERE kind = 'PROJECT' AND (data ->> 'parentProject') IS NOT NULL;
