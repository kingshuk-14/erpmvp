#!/usr/bin/env bash
# Applies EVERY module's migrations to a fresh database the way app.DatabaseMigrations does: modules in the order of its MODULES list,
# schema created first, search_path = that schema ONLY (Flyway's behaviour with schemas()/defaultSchema()), files in numeric version order,
# one transaction per file. Also fails if a db/migration/<dir> is missing from the runner list or the list names a directory that does not exist,
# or if a version number repeats inside a module. Checksums/repeatables are irrelevant here; this is NOT Flyway itself (see docs/MVN_FIRST_RUN.md).
# Usage: flyway-all.sh [database-name]   (default av_flyway${DB_SUFFIX})
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; MIG="$HERE/../src/main/resources/db/migration"; DB=${1:-av_flyway${DB_SUFFIX:-}}
RUNNER="$HERE/../src/main/java/com/alphaxine/alphavyne/app/DatabaseMigrations.java"
psql -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB" postgres || exit 2
IFS=, read -ra A <<<"$(sed -n 's/.*MODULES = List.of(\(.*\));/\1/p' "$RUNNER" | tr -d '" ')"
fail=0
for d in $(ls "$MIG"); do [[ " ${A[*]} " == *" $d "* ]] || { echo "FAIL migration directory not listed in DatabaseMigrations.MODULES: $d"; fail=1; }; done
files=0
for m in "${A[@]}"; do
  [ -d "$MIG/$m" ] || { echo "FAIL DatabaseMigrations.MODULES lists '$m' but db/migration/$m does not exist"; fail=1; continue; }
  dups=$(ls "$MIG/$m" | sed -E 's/^V([0-9]+)__.*/\1/' | sort -n | uniq -d); [ -z "$dups" ] || { echo "FAIL duplicate version(s) in $m: $dups"; fail=1; }
  bad=$(ls "$MIG/$m" | grep -v -E '^V[0-9]+__[A-Za-z0-9_]+\.sql$'); [ -z "$bad" ] || { echo "FAIL file name not matching V<n>__name.sql in $m: $bad"; fail=1; }
  psql -qc "CREATE SCHEMA IF NOT EXISTS $m" "$DB"
  for f in $(ls "$MIG/$m" | sed -E 's/^V([0-9]+)__.*/\1 &/' | sort -n | awk '{print $2}'); do
    out=$(PGOPTIONS="-c search_path=$m" psql -q -v ON_ERROR_STOP=1 -1 -f "$MIG/$m/$f" "$DB" 2>&1 >/dev/null) || { echo "FAIL $m/$f: $out"; fail=1; }
    files=$((files+1))
  done
done
echo "flyway-all: ${#A[@]} modules, $files migration files, $(psql -qAt -c "select count(*) from information_schema.tables where table_schema not in ('pg_catalog','information_schema')" "$DB") tables, database $DB"
[ $fail = 0 ] && echo "PASS all migrations apply in runner order" || echo "FAILED"
exit $fail
