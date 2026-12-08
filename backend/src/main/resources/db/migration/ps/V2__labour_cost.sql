-- Labour cost bookings from approved timesheets (WP-04): a PSCOST booking made from timesheet hours carries data.source = 'LABOUR' and data.labourKey = timesheet|date|activity.
-- A POSTED booking with a given key may exist only once per project, which makes booking idempotent even under concurrent requests. Reversed bookings keep their key and do not count.
CREATE UNIQUE INDEX record_pscost_labour_key ON ps.record ((data ->> 'project'), (data ->> 'labourKey')) WHERE kind = 'PSCOST' AND status = 'POSTED' AND (data ->> 'labourKey') IS NOT NULL;
