-- Wave B1 CRM (CRM-013 lead assignment rules, CRM-016 sales processes): shape checks for the two new reference kinds, and a partial index for the open-lead count the assignment rule takes per owner.
-- ADDITIVE ONLY; the extra fields of the stage, the opportunity and its lines live in the jsonb of the existing records. Rollback: drop the two constraints and the index.
ALTER TABLE crm.record ADD CONSTRAINT salesprocess_shape CHECK (
  kind <> 'ref.SALES_PROCESS' OR (
    COALESCE(btrim(data ->> 'name') <> '', false)
    AND ((data ->> 'oppType') IS NULL OR (data ->> 'oppType') IN ('NEW_BUSINESS', 'EXPANSION', 'RENEWAL', 'PARTNER'))
  )
);
ALTER TABLE crm.record ADD CONSTRAINT leadassignrule_shape CHECK (
  kind <> 'ref.LEAD_ASSIGN_RULE' OR (
    COALESCE(btrim(data ->> 'owners') <> '', false)
    AND COALESCE((data ->> 'sequence') ~ '^[0-9]{1,6}$', false)
    AND ((data ->> 'capacity') IS NULL OR (data ->> 'capacity') ~ '^[0-9]{1,6}$')
  )
);
CREATE INDEX record_lead_open_owner ON crm.record ((data ->> 'owner')) WHERE kind = 'LEAD' AND status IN ('NEW', 'QUALIFIED');
