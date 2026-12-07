#!/usr/bin/env bash
# Re-checks the SQL the Jdbc* stores really executed (recorded by the JdbcTemplate stand-in when AV_ARGTYPES=<file> is set, e.g. by pg-stores.sh)
# the way the REAL pgjdbc driver would send it: each ? becomes $n with the PostgreSQL type pgjdbc binds for the Java argument class
# (String -> varchar, Long -> int8, LocalDate -> date, OffsetDateTime -> timestamptz, ...), via PREPARE. The psql-backed stand-in inlines
# literals, which PostgreSQL types leniently (an 'xxx' literal is accepted for a date, jsonb or numeric column), so a statement can pass pg-stores
# and still fail under JDBC with "operator does not exist: date >= character varying" or "column is of type jsonb but expression is of type character varying".
# Java classes pgjdbc cannot bind (Instant, Enum, Map, List, ...) are reported as failures. null and java.sql.Timestamp stay untyped (Spring asks the
# server for the type of a null; pgjdbc sends setTimestamp untyped).
# Usage: jdbc-typed.sh <argtypes-file> [database]
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; F="${1:?argtypes file}"; DB="${2:-av_typed${DB_SUFFIX:-}}"
"$HERE/flyway-all.sh" "$DB" | tail -2
python3 -I - "$F" "$DB" <<'PY'
import sys, subprocess
f, db = sys.argv[1], sys.argv[2]
OID = {"java.lang.String":"varchar","java.lang.Long":"int8","java.lang.Integer":"int4","java.lang.Short":"int2","java.math.BigDecimal":"numeric",
       "java.lang.Boolean":"bool","java.time.LocalDate":"date","java.time.OffsetDateTime":"timestamptz","java.time.LocalDateTime":"timestamp",
       "java.lang.Double":"float8","java.lang.Float":"float4","java.util.UUID":"uuid","[B":"bytea","null":"unknown","java.sql.Timestamp":"unknown"}
seen, bad, n = set(), 0, 0
for line in open(f, encoding="utf-8"):
    line = line.rstrip("\n")
    if not line or line in seen: continue
    seen.add(line)
    sql, _, types = line.partition("\t")
    ts = types.split(",") if types else []
    out, q, k = [], False, 0
    for ch in sql:
        if ch == "'": q = not q
        if ch == "?" and not q:
            k += 1; out.append("$%d" % k)
        else: out.append(ch)
    if k != len(ts):
        print("FAIL placeholder/argument count differs (%d vs %d): %s" % (k, len(ts), sql)); bad += 1; continue
    unsupported = [t for t in ts if t not in OID]
    if unsupported:
        print("FAIL pgjdbc cannot bind %s: %s" % (",".join(unsupported), sql)); bad += 1; continue
    n += 1
    stmt = "PREPARE t%s AS %s" % ("(" + ",".join(OID[t] for t in ts) + ")" if ts else "", "".join(out))
    r = subprocess.run(["psql", "-q", "-v", "ON_ERROR_STOP=1", "-c", stmt, db], capture_output=True, text=True)
    if r.returncode != 0:
        bad += 1; print("FAIL %s\n     types=%s\n     sql=%s" % (r.stderr.strip().splitlines()[0] if r.stderr.strip() else "?", types, sql))
print("jdbc-typed: %d distinct (sql, argument types) prepared with pgjdbc-style types, %d failed" % (n, bad))
sys.exit(1 if bad else 0)
PY
