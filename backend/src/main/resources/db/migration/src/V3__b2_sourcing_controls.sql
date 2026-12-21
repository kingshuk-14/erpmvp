-- Wave B2 Sourcing (gap rows SRC-xxx of wave B1). ADDITIVE ONLY: indexes, CHECK constraints and unique guarantees on src.record; no column changes (fields live in jsonb).
-- Rollback: DROP INDEX src.record_b2_rfq, src.record_b2_vendor, src.record_b2_person, src.biddeval_one_per_evaluator, src.attest_type_ck_idx; ALTER TABLE src.record DROP CONSTRAINT attest_shape, bideval_shape, supcar_shape, splitaward_shape, svccatalog_shape, regreq_shape;

CREATE INDEX record_b2_rfq    ON src.record (kind, (data ->> 'rfq'))    WHERE kind IN ('RFXQA', 'SPLITAWARD', 'BIDEVAL', 'ATTEST');
CREATE INDEX record_b2_vendor ON src.record (kind, (data ->> 'vendor')) WHERE kind IN ('RFXQA', 'ATTEST', 'SUPCAR');
CREATE INDEX record_b2_person ON src.record ((data ->> 'person'), (data ->> 'attestType')) WHERE kind = 'ATTEST';

-- an evaluator has one live scoring per event (a withdrawn one may be replaced)
CREATE UNIQUE INDEX biddeval_one_per_evaluator ON src.record ((data ->> 'rfq'), (data ->> 'evaluator')) WHERE kind = 'BIDEVAL' AND status <> 'WITHDRAWN';

ALTER TABLE src.record ADD CONSTRAINT attest_shape CHECK (kind <> 'ATTEST' OR COALESCE(
  (data ->> 'attestType') IN ('NDA', 'COI', 'CODE_OF_CONDUCT') AND ((data ->> 'person') IS NOT NULL OR (data ->> 'vendor') IS NOT NULL), false));
ALTER TABLE src.record ADD CONSTRAINT bideval_shape CHECK (kind <> 'BIDEVAL' OR COALESCE(
  (data ->> 'coi') IN ('NONE', 'CONFLICT') AND (data ->> 'rfq') IS NOT NULL AND btrim(COALESCE(data ->> 'evaluator', '')) <> '', false));
ALTER TABLE src.record ADD CONSTRAINT supcar_shape CHECK (kind <> 'SUPCAR' OR COALESCE(
  (data ->> 'severity') IN ('LOW', 'MEDIUM', 'HIGH') AND btrim(data ->> 'issue') <> '' AND (data ->> 'vendor') IS NOT NULL, false));
ALTER TABLE src.record ADD CONSTRAINT splitaward_shape CHECK (kind <> 'SPLITAWARD' OR COALESCE((data ->> 'rfq') IS NOT NULL AND (data ->> 'contractValidTo') IS NOT NULL, false));
ALTER TABLE src.record ADD CONSTRAINT svccatalog_shape CHECK (kind <> 'ref.SVC_CATALOG' OR COALESCE(btrim(data ->> 'uom') <> '' AND ((data ->> 'indicativeRate') IS NULL OR (data ->> 'indicativeRate') ~ '^[0-9]+$'), false));
ALTER TABLE src.record ADD CONSTRAINT regreq_shape CHECK (kind <> 'ref.REG_REQUIREMENT' OR COALESCE(btrim(data ->> 'requiredDocTypes') <> '', false));
