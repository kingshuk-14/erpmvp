-- Gap wave B1/B2 (HCM): lookups of the new kinds by the fields the services read on every save. Additive and reversible (DROP INDEX); no data changes.
CREATE INDEX IF NOT EXISTS record_attendance_day ON hcm.record ((data->>'employee'), (data->>'date')) WHERE kind = 'ATTENDANCE';
CREATE INDEX IF NOT EXISTS record_empasset_holder ON hcm.record ((data->>'employee')) WHERE kind = 'EMPASSET' AND status = 'ISSUED';
CREATE INDEX IF NOT EXISTS record_policyack_policy ON hcm.record ((data->>'policy'), status) WHERE kind = 'POLICYACK';
CREATE INDEX IF NOT EXISTS record_trainreq_budget ON hcm.record ((data->>'budget')) WHERE kind = 'TRAINREQ';
CREATE INDEX IF NOT EXISTS record_orghistory_object ON hcm.record ((data->>'objectKind'), (data->>'objectNumber')) WHERE kind = 'ORGHISTORY';
CREATE INDEX IF NOT EXISTS record_empchange_due ON hcm.record ((data->>'effectiveDate')) WHERE kind = 'EMPCHANGE' AND status = 'SCHEDULED';
CREATE INDEX IF NOT EXISTS record_emp_orgunit ON hcm.record ((data->>'orgUnit')) WHERE kind = 'EMPLOYEE';
