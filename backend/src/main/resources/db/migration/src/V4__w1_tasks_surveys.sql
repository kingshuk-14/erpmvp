-- Wave W1 Sourcing: shape checks for the task plan and supplier surveys, and an index for survey lookup by vendor. ADDITIVE ONLY; every check is null-safe (COALESCE).
-- Rollback: ALTER TABLE src.record DROP CONSTRAINT srctask_shape, supsurvey_shape; DROP INDEX supsurvey_vendor_idx;
ALTER TABLE src.record ADD CONSTRAINT srctask_shape CHECK (
  kind <> 'SRC_TASK' OR COALESCE(btrim(data ->> 'title') <> '' AND btrim(data ->> 'rfq') <> '' AND ((data ->> 'dueDate') IS NULL OR (data ->> 'dueDate') ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'), false)
);
ALTER TABLE src.record ADD CONSTRAINT supsurvey_shape CHECK (
  kind <> 'SUPSURVEY' OR COALESCE(btrim(data ->> 'vendor') <> '' AND btrim(data ->> 'period') <> '', false)
);
CREATE INDEX supsurvey_vendor_idx ON src.record ((data ->> 'vendor')) WHERE kind = 'SUPSURVEY';
