-- Wave W3 Projects (PS-024 overhead surcharge): lookups of the overhead the true-up has already charged on a project, and the runs of a project. ADDITIVE ONLY.
-- Rollback: DROP INDEX pscost_overhead_rule_idx; DROP INDEX pscost_overhead_run_idx; DROP INDEX psoverhead_project_idx;
CREATE INDEX pscost_overhead_rule_idx ON ps.record ((data ->> 'project'), (data ->> 'overheadRule')) WHERE kind = 'PSCOST' AND data ->> 'overheadRule' IS NOT NULL;
CREATE INDEX pscost_overhead_run_idx ON ps.record ((data ->> 'overheadRun')) WHERE kind = 'PSCOST' AND data ->> 'overheadRun' IS NOT NULL;
CREATE INDEX psoverhead_project_idx ON ps.record ((data ->> 'project'), status) WHERE kind = 'PS_OVERHEAD';
