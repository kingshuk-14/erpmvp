#!/usr/bin/env bash
# WP-12 item 6 on a real PostgreSQL: applies deploy/postgres/roles.sql, runs EVERY module migration as the migration role, then proves with
# harness.PostgresRolesTest that the runtime role is DML-only and that app.DbRoleGuard tells the two apart. Role names carry DB_SUFFIX (roles are cluster-wide).
# Needs a superuser connection (PG* environment), JDK 21 and a finished standin/build.sh ($OUT).
set -u
OUT="${OUT:-/tmp/avb}"; HERE="$(cd "$(dirname "$0")" && pwd)"; MIG="$HERE/../src/main/resources/db/migration"; ROOT="$HERE/../.."
SFX="${DB_SUFFIX:-}"; DB="av_roles${SFX}"; MROLE="av_mig${SFX}"; RROLE="av_rt${SFX}"
export PGDATABASE=postgres
psql -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB" || exit 2
psql -qc "DROP OWNED BY $MROLE" -c "DROP ROLE IF EXISTS $MROLE" -c "DROP OWNED BY $RROLE" -c "DROP ROLE IF EXISTS $RROLE" >/dev/null 2>&1
export PGDATABASE=$DB
psql -q -v ON_ERROR_STOP=1 -v migrator="$MROLE" -v runtime="$RROLE" -v migrator_pw="mig-pw-not-a-secret" -v runtime_pw="rt-pw-not-a-secret" -f "$ROOT/deploy/postgres/roles.sql" >/dev/null || { echo "roles.sql failed"; exit 2; }
psql -q -v ON_ERROR_STOP=1 -v migrator="$MROLE" -v runtime="$RROLE" -v migrator_pw="mig-pw-not-a-secret" -v runtime_pw="rt-pw-not-a-secret" -f "$ROOT/deploy/postgres/roles.sql" >/dev/null || { echo "roles.sql is not idempotent"; exit 2; }
for m in audit masterdata numbering iam org config documents fi workflow events mm wm src crm sd plm pp qm co pm ps hcm ewm tm migration mail ops notify privacy calendar; do
  for f in $(ls "$MIG/$m"/V*.sql | sort -V); do PGOPTIONS="-c role=$MROLE" psql -q -v ON_ERROR_STOP=1 -f "$f" >/dev/null 2>&1 || { echo "migration as $MROLE failed: $f"; PGOPTIONS="-c role=$MROLE" psql -q -v ON_ERROR_STOP=1 -f "$f" 2>&1 | tail -3; exit 2; }; done
done
# re-run the grants for objects that already exist (the upgrade path), then test
psql -q -v ON_ERROR_STOP=1 -v migrator="$MROLE" -v runtime="$RROLE" -v migrator_pw="mig-pw-not-a-secret" -v runtime_pw="rt-pw-not-a-secret" -f "$ROOT/deploy/postgres/roles.sql" >/dev/null || exit 2
rm -rf "$OUT/pgroles"; mkdir -p "$OUT/pgroles"
javac -Xlint:-options -proc:none -cp "$OUT/main:$OUT/test" -d "$OUT/pgroles" "$HERE/../standin/pg/harness/PostgresRolesTest.java" "$HERE/../standin/src/harness/PgBackend.java" 2>&1 | grep -v "^Picked" | grep -v "^Note"; [ "${PIPESTATUS[0]}" = 0 ] || exit 2
( cd "$HERE/.." && AV_PG_DB=$DB AV_MIG=$MROLE AV_RT=$RROLE java -cp "$OUT/main:$OUT/test:$OUT/pgroles" harness.MiniJunit "$OUT/pgroles" PostgresRolesTest 2>&1 | grep -v "^Picked" ); rc=${PIPESTATUS[0]}
export PGDATABASE=postgres
[ -n "${KEEP_DB:-}" ] || { psql -qc "DROP DATABASE $DB" -c "DROP OWNED BY $MROLE" -c "DROP ROLE $MROLE" -c "DROP OWNED BY $RROLE" -c "DROP ROLE $RROLE" >/dev/null 2>&1; }
exit $rc
