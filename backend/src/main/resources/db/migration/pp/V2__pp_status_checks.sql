-- Module pp, wave 9b: database-level guard for the statuses of the two documents whose life cycle grew.
--   PLANORDER gained FIRMED (planner firmed it: later MRP runs keep it), PRODORDER gained CLOSED (settled and closed: nothing can be booked any more).
-- Additive only: no column or table is touched, no data is rewritten. Every status written by the previous application version satisfies the checks, so a rolling upgrade and a rollback of the
-- application are both safe (an older application simply never writes the new statuses).
-- One-line rollback of this migration: ALTER TABLE pp.record DROP CONSTRAINT record_status_planorder, DROP CONSTRAINT record_status_prodorder;
ALTER TABLE pp.record ADD CONSTRAINT record_status_planorder CHECK (kind <> 'PLANORDER' OR status IN ('OPEN', 'FIRMED', 'CONVERTED', 'CANCELLED'));
ALTER TABLE pp.record ADD CONSTRAINT record_status_prodorder CHECK (kind <> 'PRODORDER' OR status IN ('CREATED', 'RELEASED', 'IN_PROGRESS', 'TECO', 'SETTLED', 'CLOSED', 'CANCELLED'));
