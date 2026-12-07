# Shared helpers of the ops scripts (sourced, not run). PostgreSQL connection uses the standard libpq variables: PGHOST, PGPORT, PGUSER, PGPASSWORD (or ~/.pgpass), PGDATABASE.
set -euo pipefail
ts() { date -u +%Y%m%dT%H%M%SZ; }
say() { printf '%s %s\n' "$(date -u +%H:%M:%S)" "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "$1 is required but not installed"; }
sha() { sha256sum "$1" | cut -d' ' -f1; }
# "schema.table<TAB>exact row count" for every ordinary table of the application schemas (the module schemas), sorted. Exact counts (count(*)), not estimates.
# The module list is the single source of truth app.DatabaseMigrations.MODULES; here every schema that has tables, except system ones, is covered.
table_counts() {  # $1 = database
  local db="$1" q
  q=$(psql -X -At -d "$db" -c "SELECT string_agg(format('SELECT %L AS t, count(*) AS n FROM %I.%I', schemaname||'.'||tablename, schemaname, tablename), ' UNION ALL ' ORDER BY schemaname, tablename)
        FROM pg_tables WHERE schemaname NOT IN ('pg_catalog','information_schema','public') AND schemaname NOT LIKE 'pg_%'")
  [ -z "$q" ] && return 0
  psql -X -At -F $'\t' -d "$db" -c "SELECT t, n FROM ($q) x ORDER BY t"
}
# Heads of the per-company ledger hash chains ("company last_seq last_hash" per line), or "none" if there is no ledger table or no company.
ledger_head() {  # $1 = database
  local out
  out=$(psql -X -At -F ' ' -d "$1" -c "SELECT company_code, last_seq, last_hash FROM fi.ledger_head ORDER BY company_code" 2>/dev/null || true)
  [ -n "$out" ] && echo "$out" || echo none
}
# Number of ledger entries whose prev_hash does not equal the hash of the previous entry of the same company (0 = every chain links up), or -1 if there is no ledger.
chain_breaks() {  # $1 = database
  psql -X -At -d "$1" -c "SELECT count(*) FROM fi.journal_entry e JOIN fi.journal_entry p ON p.company_code = e.company_code AND p.seq = e.seq - 1 WHERE e.prev_hash <> p.hash" 2>/dev/null || echo -1
}
