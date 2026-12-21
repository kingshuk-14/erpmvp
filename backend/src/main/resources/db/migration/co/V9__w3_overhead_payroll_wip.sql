-- Wave W3 Controlling (CO-021 overhead rules, CO-069 payroll cost transfer, CO-036 WIP runs): shape checks, one live transfer per payroll run, lookups for the true-up. ADDITIVE ONLY.
-- Rollback: ALTER TABLE co.record DROP CONSTRAINT overhead_rule_shape, DROP CONSTRAINT payroll_map_shape; DROP INDEX copayrollcost_run_idx; DROP INDEX cowip_run_date_idx; DROP INDEX actual_overhead_rule_idx; DROP INDEX actual_overhead_run_idx; DROP INDEX actual_payroll_run_idx;
ALTER TABLE co.record ADD CONSTRAINT overhead_rule_shape CHECK (
  kind <> 'ref.CO_OVERHEAD_RULE' OR (
    COALESCE(data ->> 'objectType', '') IN ('ORDER', 'COST_CENTRE', 'PROJECT', 'PRODUCT')
    AND COALESCE(data ->> 'rateBp', '') ~ '^[0-9]+$'
    AND COALESCE(btrim(data ->> 'debitElement') <> '', false) AND COALESCE(btrim(data ->> 'creditElement') <> '', false) AND COALESCE(btrim(data ->> 'creditCostCentre') <> '', false)
    AND data ->> 'debitElement' <> data ->> 'creditElement')
);
ALTER TABLE co.record ADD CONSTRAINT payroll_map_shape CHECK (
  kind <> 'ref.CO_PAYROLL_MAP' OR (COALESCE(data ->> 'treatment', '') IN ('COST', 'EXCLUDE') AND (data ->> 'treatment' <> 'COST' OR COALESCE(btrim(data ->> 'costElement') <> '', false)))
);
CREATE UNIQUE INDEX copayrollcost_run_idx ON co.record ((data ->> 'payRun')) WHERE kind = 'CO_PAYROLL_COST' AND status IN ('DRAFT', 'POSTED');
CREATE UNIQUE INDEX cowip_run_date_idx ON co.record (company_code, doc_date) WHERE kind = 'CO_WIP_RUN' AND status = 'POSTED';
CREATE INDEX actual_overhead_rule_idx ON co.record ((data ->> 'overheadRule')) WHERE kind = 'COACTUAL' AND data ->> 'overheadRule' IS NOT NULL;
CREATE INDEX actual_overhead_run_idx ON co.record ((data ->> 'overheadRun')) WHERE kind = 'COACTUAL' AND data ->> 'overheadRun' IS NOT NULL;
CREATE INDEX actual_payroll_run_idx ON co.record ((data ->> 'payrollRun')) WHERE kind = 'COACTUAL' AND data ->> 'payrollRun' IS NOT NULL;
