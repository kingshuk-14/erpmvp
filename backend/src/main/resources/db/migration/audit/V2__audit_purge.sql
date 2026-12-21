-- PLATFORM-073: controlled purge of old audit events. The table stays append-only and immutable for every normal statement; the only way to remove rows is this
-- function, which refuses a cutoff younger than 90 days (a hard floor that configuration cannot lower) and writes an audit event about the purge itself.
-- The function is SECURITY DEFINER (runs as the migration role that owns the table); the runtime role gets EXECUTE only (deploy/postgres/roles.sql).
CREATE OR REPLACE FUNCTION audit.forbid_change() RETURNS trigger AS $$
BEGIN
  -- a delete passes only inside audit.purge_before (SECURITY DEFINER, so current_user is the table owner) and while its own flag is set; the runtime role can never satisfy the owner test
  IF TG_OP = 'DELETE' AND current_setting('audit.purge_allowed', true) = 'on' AND current_user = (SELECT relowner::regrole::text FROM pg_class WHERE oid = 'audit.event'::regclass) THEN RETURN OLD; END IF;
  RAISE EXCEPTION 'audit.event is append-only and immutable (% attempted)', TG_OP;
END $$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION audit.purge_before(cutoff TIMESTAMPTZ) RETURNS BIGINT AS $$
DECLARE n BIGINT;
BEGIN
  IF cutoff > now() - interval '90 days' THEN
    RAISE EXCEPTION 'audit.purge_before: the cutoff must be at least 90 days in the past (got %)', cutoff;
  END IF;
  PERFORM set_config('audit.purge_allowed', 'on', true);
  DELETE FROM audit.event WHERE at < cutoff;
  GET DIAGNOSTICS n = ROW_COUNT;
  PERFORM set_config('audit.purge_allowed', 'off', true);
  INSERT INTO audit.event (at, actor, module, action, object_type, object_id, detail)
    VALUES (now(), 'system', 'audit', 'AUDIT_PURGED', 'audit', 'retention', n || ' events older than ' || cutoff || ' removed');
  RETURN n;
END $$ LANGUAGE plpgsql SECURITY DEFINER SET search_path = audit, pg_temp;

REVOKE ALL ON FUNCTION audit.purge_before(TIMESTAMPTZ) FROM PUBLIC;
