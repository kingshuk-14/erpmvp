-- HCM-132: lookups by employee, login, manager and timesheet week are what the HR screens, reports and rules do all day; the generic JSONB table had no index for them.
-- Additive and reversible (DROP INDEX); no data changes. Partial indexes keep them small.
CREATE INDEX IF NOT EXISTS record_data_employee ON hcm.record (kind, (data->>'employee')) WHERE data ? 'employee';
CREATE INDEX IF NOT EXISTS record_emp_username ON hcm.record ((data->>'userName')) WHERE kind = 'EMPLOYEE';
CREATE INDEX IF NOT EXISTS record_emp_manager ON hcm.record ((data->>'manager')) WHERE kind = 'EMPLOYEE';
CREATE INDEX IF NOT EXISTS record_ts_week ON hcm.record ((data->>'weekStart')) WHERE kind = 'TIMESHEET';
