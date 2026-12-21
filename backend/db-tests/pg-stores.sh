#!/usr/bin/env bash
# Runs the REAL Jdbc* repositories and services against a REAL PostgreSQL (harness.PostgresStoreTest via a psql session bridge).
# Needs: psql + a server, JDK 21. Run standin/build.sh first (compiles main + test classes into $OUT).
set -u
OUT="${OUT:-/tmp/avb}"; HERE="$(cd "$(dirname "$0")" && pwd)"; MIG="$HERE/../src/main/resources/db/migration"; DB=av_pgstores${DB_SUFFIX:-}
ALL=${PG_CLASSES:-"PostgresStoreTest PostgresW2Test PostgresWaveW1Test PostgresDocTest PostgresP2PTest PostgresO2CTest PostgresSecurityTest PostgresAiTest PostgresPSTest PostgresCloseTest PostgresCoCostTest PostgresWave5Test PostgresWave6Test PostgresWave7Test PostgresWave8TdsTest PostgresInvoicePdfTest PostgresPoPdfTest PostgresMigrationTest PostgresWave8Test PostgresServiceAccrualTest PostgresPilotScenariosTest PostgresWave14ReconTest PostgresPortalTest PostgresWave8ClosureTest PostgresMigrationReconTest PostgresMailTest PostgresFxTest PostgresWave9FinanceTest PostgresPpTest PostgresQmTest PostgresA1FinCoTest PostgresLedgerDimensionsTest PostgresA2PayablesTest PostgresGstTest PostgresRevenueTest PostgresGapA1Test PostgresW1Test PostgresHcmB1Test PostgresWaveB1Test PostgresWaveB2FinTest PostgresWaveB2Test PostgresW1FinCoTest PostgresW1CommitmentsTest PostgresW2FinCoTest PostgresWaveW2Test PostgresW2IntegrationTest PostgresW3FiTest PostgresW3FiBTest PostgresW3CoPsTest PostgresWaveW3Test PostgresW3Test PostgresW3IntegrationTest PostgresW4Test"}
rc_all=0
for cls in $ALL; do
  export PGDATABASE=postgres
  psql -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB" || exit 2
  export PGDATABASE=$DB
  for m in audit masterdata numbering iam org config documents fi workflow events mm wm src crm sd plm pp qm co pm ps hcm ewm tm migration mail ops notify privacy calendar; do
    for f in $(ls "$MIG/$m"/V*.sql | sort -V); do psql -q -v ON_ERROR_STOP=1 -f "$f" >/dev/null 2>&1 || { echo "migration failed: $f"; exit 2; }; done
  done
  rm -rf "$OUT/pg"; mkdir -p "$OUT/pg"
  javac -Xlint:-options -proc:none -cp "$OUT/main:$OUT/test" -d "$OUT/pg" "$HERE/../standin/pg/harness/"*.java 2>&1 | grep -v "^Picked" | grep -v "^Note"; [ "${PIPESTATUS[0]}" = 0 ] || exit 2
  ( cd "$HERE/.." && AV_PG_DB=$DB java -cp "$OUT/main:$OUT/test:$OUT/pg" harness.MiniJunit "$OUT/pg" "$cls" 2>&1 | grep -v "^Picked" ) ; rc=${PIPESTATUS[0]}
  [ "$rc" = 0 ] || rc_all=$rc
  # KEEP_DB=1 leaves the last database in place (ops/restore-drill.sh backs it up); with several classes only the last one is kept
  export PGDATABASE=postgres; [ -n "${KEEP_DB:-}" ] || psql -qc "DROP DATABASE $DB"
done
exit $rc_all
