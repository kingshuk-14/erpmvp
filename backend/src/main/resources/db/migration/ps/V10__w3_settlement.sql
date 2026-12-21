-- Wave W3 Projects (PS-034 settlement): shape checks for the settlement profile, rule and document. ADDITIVE ONLY.
-- Rollback: ALTER TABLE ps.record DROP CONSTRAINT settlement_rule_shape, DROP CONSTRAINT settlement_profile_shape; DROP INDEX pssettlement_project_idx; DROP INDEX settlement_rule_project_idx;
ALTER TABLE ps.record ADD CONSTRAINT settlement_profile_shape CHECK (
  kind <> 'ref.PS_SETTLEMENT_PROFILE' OR COALESCE(btrim(data ->> 'name') <> '', false)
);
ALTER TABLE ps.record ADD CONSTRAINT settlement_rule_shape CHECK (
  kind <> 'ref.PS_SETTLEMENT_RULE' OR (COALESCE(btrim(data ->> 'project') <> '', false) AND COALESCE(btrim(data ->> 'receiverType') <> '', false) AND COALESCE(btrim(data ->> 'receiver') <> '', false))
);
CREATE INDEX pssettlement_project_idx ON ps.record ((data ->> 'project'), status) WHERE kind = 'PSSETTLEMENT';
CREATE INDEX settlement_rule_project_idx ON ps.record ((data ->> 'project')) WHERE kind = 'ref.PS_SETTLEMENT_RULE';
