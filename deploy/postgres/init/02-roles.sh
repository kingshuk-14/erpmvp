#!/bin/sh
# Runs once on first start of an empty data volume (after 01-pgvector.sql), as the bootstrap user. Creates the separate migration and runtime
# database users (WP-12, A-246); see deploy/postgres/roles.sql. Passwords come from the container environment, never from this file.
set -eu
: "${DB_MIGRATE_PASSWORD:?set DB_MIGRATE_PASSWORD}" "${DB_APP_PASSWORD:?set DB_APP_PASSWORD}"
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v migrator="${DB_MIGRATE_USER:-alphavyne_migrator}" -v runtime="${DB_APP_USER:-alphavyne_app}" \
  -v migrator_pw="$DB_MIGRATE_PASSWORD" -v runtime_pw="$DB_APP_PASSWORD" -f /docker-entrypoint-initdb.d/roles.sql.inc
