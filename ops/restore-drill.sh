#!/usr/bin/env bash
# Restore drill on a real PostgreSQL: fills a scratch database with real application data, backs it up with ops/backup.sh, restores it with ops/restore.sh
# into a second database, and proves the result (row counts, ledger hash chain, immutability triggers, object round trip, demo removal by baseline restore).
#
#   OUT=/tmp/avb backend/dev-harness/build.sh && OUT=/tmp/avb DB_SUFFIX=x ops/restore-drill.sh
#
# Needs psql / pg_dump / pg_restore 16, a server you may create databases on (PG* variables), JDK 21. The data is produced by the migration framework and the
# Finance importers running on the real Jdbc stores (backend/db-tests/pg-stores.sh, class PostgresMigrationTest): an opening balance, open items, reversals, partners.
HERE="$(cd "$(dirname "$0")" && pwd)"; . "$HERE/common.sh"; ROOT="$HERE/.."
SUF="${DB_SUFFIX:-}"; SRC="av_pgstores$SUF"; RST="av_drill_restored$SUF"; BASE_RST="av_drill_baseline$SUF"; WORKDIR="$(mktemp -d)"
trap 'rm -rf "$WORKDIR"; psql -X -q -d postgres -c "DROP DATABASE IF EXISTS \"$SRC\" WITH (FORCE)" -c "DROP DATABASE IF EXISTS \"$RST\" WITH (FORCE)" -c "DROP DATABASE IF EXISTS \"$BASE_RST\" WITH (FORCE)" >/dev/null 2>&1' EXIT
fails=0; t() { if [ "$2" = "$3" ]; then say "PASS  $1"; else say "FAIL  $1 (expected '$3', got '$2')"; fails=$((fails+1)); fi; }
export PGDATABASE=postgres
for d in "$SRC" "$RST" "$BASE_RST"; do psql -X -q -c "DROP DATABASE IF EXISTS \"$d\" WITH (FORCE)"; done

say "1. baseline: a freshly migrated database (what a go-live starts from) and its backup"
"$ROOT/backend/db-tests/flyway-all.sh" "$BASE_RST" | tail -2
mkdir -p "$WORKDIR/backups" "$WORKDIR/objects-src" "$WORKDIR/objects-restored"
BASE_BACKUP=$(PGDATABASE="$BASE_RST" BACKUP_DIR="$WORKDIR/backups" STORAGE_BACKEND=none "$HERE/backup.sh" | tail -1)

say "2. real data: migration framework + Finance importers on the real stores (PostgresMigrationTest), database kept"
( cd "$ROOT/backend" && KEEP_DB=1 DB_SUFFIX="$SUF" PG_CLASSES=PostgresMigrationTest "$ROOT/backend/db-tests/pg-stores.sh" ) | tail -4 | tee "$WORKDIR/pg.log"
grep -q "failed 0" "$WORKDIR/pg.log" || { say "the data-producing test failed"; exit 2; }
t "source database has a ledger" "$(psql -X -At -d "$SRC" -c "SELECT count(*) > 0 FROM fi.journal_entry")" "t"

say "3. object storage: immutable, content-addressed blobs on a local volume"
for i in 1 2 3 4 5; do mkdir -p "$WORKDIR/objects-src/ab$i"; head -c $((2000 * i)) /dev/urandom | base64 > "$WORKDIR/objects-src/ab$i/blob$i"; done
( cd "$WORKDIR/objects-src" && find . -type f | sort | xargs sha256sum ) > "$WORKDIR/objects-src.sha"

say "4. backup"
B=$(PGDATABASE="$SRC" BACKUP_DIR="$WORKDIR/backups" STORAGE_BACKEND=local STORAGE_LOCAL_DIR="$WORKDIR/objects-src" "$HERE/backup.sh" | tail -1)
t "manifest and checksums exist" "$([ -f "$B/manifest.txt" ] && [ -f "$B/SHA256SUMS" ] && echo yes)" "yes"

say "5. restore into a second database and verify"
start=$(date +%s)
"$HERE/restore.sh" --from "$B" --target-db "$RST" --objects-to "$WORKDIR/objects-restored" | tee "$WORKDIR/restore.log" | sed 's/^/    /'
t "restore script reports verified" "$(grep -c 'RESTORE VERIFIED' "$WORKDIR/restore.log")" "1"
say "measured restore time for this data set: $(( $(date +%s) - start )) s"
t "row counts identical for every table" "$(diff <(table_counts "$SRC") <(table_counts "$RST") >/dev/null && echo same)" "same"
t "ledger chain heads identical" "$(ledger_head "$RST")" "$(ledger_head "$SRC")"
t "ledger hash chain links up" "$(chain_breaks "$RST")" "0"
t "import batches survived" "$(psql -X -At -d "$RST" -c "SELECT count(*) FROM migration.import_batch")" "$(psql -X -At -d "$SRC" -c "SELECT count(*) FROM migration.import_batch")"
t "objects identical after the round trip" "$(cd "$WORKDIR/objects-restored" && find . -type f | sort | xargs sha256sum | diff - "$WORKDIR/objects-src.sha" >/dev/null && echo same)" "same"

say "6. a damaged backup is refused"
cp -r "$B" "$WORKDIR/damaged"; printf 'x' >> "$WORKDIR/damaged/db.dump"
if "$HERE/restore.sh" --from "$WORKDIR/damaged" --target-db "${RST}_bad" >/dev/null 2>&1; then say "FAIL  damaged backup was accepted"; fails=$((fails+1)); else say "PASS  damaged backup is refused (checksum)"; fi
psql -X -q -d postgres -c "DROP DATABASE IF EXISTS \"${RST}_bad\" WITH (FORCE)"
if "$HERE/restore.sh" --from "$B" --target-db "$RST" >/dev/null 2>&1; then say "FAIL  restore over an existing database was accepted"; fails=$((fails+1)); else say "PASS  restore over an existing database is refused without --replace"; fi

say "7. demo / pilot-data removal by baseline restore (ops/demo/remove-demo.sh semantics): restoring the baseline backup removes everything loaded after it"
psql -X -q -d postgres -c "DROP DATABASE IF EXISTS \"$BASE_RST\" WITH (FORCE)"
"$HERE/restore.sh" --from "$BASE_BACKUP" --target-db "$BASE_RST" >/dev/null
t "baseline has no ledger entries" "$(psql -X -At -d "$BASE_RST" -c "SELECT count(*) FROM fi.journal_entry")" "0"
t "baseline has no import batches" "$(psql -X -At -d "$BASE_RST" -c "SELECT count(*) FROM migration.import_batch")" "0"
t "the loaded database still has them (so the baseline restore is what removed them)" "$(psql -X -At -d "$SRC" -c "SELECT count(*) > 0 FROM migration.import_batch")" "t"

[ $fails -eq 0 ] && say "RESTORE DRILL PASSED" || say "RESTORE DRILL FAILED ($fails)"
exit $fails
