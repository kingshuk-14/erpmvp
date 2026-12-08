-- AlphaVyne database roles (WP-12, A-246): a MIGRATION user (DDL; used only by the one-shot migration job, MIGRATIONS_MODE=only) and a
-- RUNTIME user (DML only; used by every application replica, MIGRATIONS_MODE=skip). The application refuses to start as a DDL-capable runtime
-- user (app.DbRoleGuard). Idempotent: safe to run again after any release.
--
--   psql -d alphavyne -v ON_ERROR_STOP=1 -v migrator=alphavyne_migrator -v runtime=alphavyne_app \
--        -v migrator_pw="$DB_MIGRATE_PASSWORD" -v runtime_pw="$DB_PASSWORD" -f deploy/postgres/roles.sql
--
-- Run it as a role that may create roles (the bootstrap superuser, or the managed service's admin user such as the RDS master user).
-- Objects created later by the migration user are granted to the runtime user through default privileges; objects that already exist are
-- granted below. On a database that was created before this split run first:  REASSIGN OWNED BY <old user> TO <migrator>;  (see docs/DEPLOYMENT.md).

SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT', :'migrator') WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'migrator') \gexec
SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT', :'runtime')  WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'runtime')  \gexec
SELECT format('ALTER ROLE %I PASSWORD %L', :'migrator', :'migrator_pw') \gexec
SELECT format('ALTER ROLE %I PASSWORD %L', :'runtime',  :'runtime_pw')  \gexec

-- The runtime user is NOT a member of the migration role (membership would make it owner-equivalent).
SELECT format('GRANT CONNECT ON DATABASE %I TO %I, %I', current_database(), :'migrator', :'runtime') \gexec
SELECT format('GRANT CREATE ON DATABASE %I TO %I', current_database(), :'migrator') \gexec
SELECT format('REVOKE CREATE ON DATABASE %I FROM %I', current_database(), :'runtime') \gexec
SELECT format('REVOKE CREATE ON SCHEMA public FROM %I', :'runtime') \gexec

-- Future objects (created by the migration user):
ALTER DEFAULT PRIVILEGES FOR ROLE :"migrator" GRANT USAGE ON SCHEMAS TO :"runtime";
ALTER DEFAULT PRIVILEGES FOR ROLE :"migrator" GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO :"runtime";
ALTER DEFAULT PRIVILEGES FOR ROLE :"migrator" GRANT USAGE, SELECT ON SEQUENCES TO :"runtime";

-- Existing objects (schemas owned by the migration user):
SELECT format('GRANT USAGE ON SCHEMA %I TO %I', n.nspname, :'runtime') FROM pg_namespace n JOIN pg_roles r ON r.oid = n.nspowner WHERE r.rolname = :'migrator' \gexec
SELECT format('GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA %I TO %I', n.nspname, :'runtime') FROM pg_namespace n JOIN pg_roles r ON r.oid = n.nspowner WHERE r.rolname = :'migrator' \gexec
SELECT format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA %I TO %I', n.nspname, :'runtime') FROM pg_namespace n JOIN pg_roles r ON r.oid = n.nspowner WHERE r.rolname = :'migrator' \gexec
