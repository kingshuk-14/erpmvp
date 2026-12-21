-- Wave A2 (A-1301): indexes for the lookups of billing runs and results analysis. ADDITIVE ONLY. Rollback: DROP INDEX ps.record_svcplan_project, ps.record_revcontract_project, ps.record_pscost_project;
CREATE INDEX record_svcplan_project ON ps.record ((data ->> 'project')) WHERE kind = 'SVCPLAN';
CREATE INDEX record_revcontract_project ON ps.record ((data ->> 'project')) WHERE kind = 'REVCONTRACT';
CREATE INDEX record_pscost_project ON ps.record ((data ->> 'project')) WHERE kind = 'PSCOST';
