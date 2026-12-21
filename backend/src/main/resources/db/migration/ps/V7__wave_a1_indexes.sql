-- Wave A1 (PS-001..PS-053): lookups and one-per-key rules of the new project documents. Additive only; no data is touched.
-- Team members: who may see a project (row-level access) is read for every list and read of a project document.
CREATE INDEX record_psmember_project ON ps.record ((data ->> 'project'), (data ->> 'user')) WHERE kind = 'PSMEMBER';
-- A user holds a role on a project (or on one WBS element of it) at most once while the membership is active.
CREATE UNIQUE INDEX record_psmember_active ON ps.record ((data ->> 'project'), (data ->> 'user'), (data ->> 'role'), COALESCE(data ->> 'wbs', '')) WHERE kind = 'PSMEMBER' AND status = 'ACTIVE';
-- A project has at most one ACTIVE plan per purpose (activating a new one supersedes the old one in the same transaction).
CREATE UNIQUE INDEX record_psplan_active ON ps.record ((data ->> 'project'), (data ->> 'purpose')) WHERE kind = 'PSPLAN' AND status = 'ACTIVE';
CREATE INDEX record_psbudget_project ON ps.record ((data ->> 'project')) WHERE kind = 'PSBUDGET';
