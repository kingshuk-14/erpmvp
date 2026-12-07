#!/usr/bin/env bash
# Two simulated replicas contend for the same job lock on a REAL PostgreSQL: the exact statement JdbcClusterLock issues
# (pg_try_advisory_xact_lock(hashtextextended('alphavyne.job.<name>', 0))) in two concurrent sessions.
# Proves the lock semantics (exclusive while the first transaction runs, free after commit/rollback, released when the holder's
# connection is killed, independent per job name). Does NOT exercise Spring's @Transactional or the JDBC driver (JdbcClusterLock itself is untested here).
set -u
DB=av_cluster${DB_SUFFIX:-}
export PGDATABASE=postgres
psql -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB" || exit 2
export PGDATABASE=$DB
pass=0; fail=0
ok()  { echo "PASS  $1"; pass=$((pass+1)); }
bad() { echo "FAIL  $1 ($2)"; fail=$((fail+1)); }
LOCK() { echo "SELECT pg_try_advisory_xact_lock(hashtextextended('alphavyne.job.$1', 0))"; }
T=/tmp/avb_cluster_$$; mkdir -p $T
# replica A: takes the lock, "runs the job" for 4 s inside its transaction
( psql -qAt -c "BEGIN" -c "$(LOCK outbox-dispatch)" -c "SELECT pg_sleep(4)" -c "COMMIT" > $T/a.out 2>&1 ) &
APID=$!
sleep 1.5
b1=$(psql -qAt -c "BEGIN" -c "$(LOCK outbox-dispatch)" -c "ROLLBACK" | grep -E '^(t|f)$' | head -1)
other=$(psql -qAt -c "BEGIN" -c "$(LOCK src-risk-refresh)" -c "ROLLBACK" | grep -E '^(t|f)$' | head -1)
wait $APID
a=$(grep -E '^(t|f)$' $T/a.out | head -1)
b2=$(psql -qAt -c "BEGIN" -c "$(LOCK outbox-dispatch)" -c "COMMIT" | grep -E '^(t|f)$' | head -1)
[ "$a" = "t" ] && ok "replica A obtained the lock" || bad "replica A obtained the lock" "$a"
[ "$b1" = "f" ] && ok "replica B refused while A is running" || bad "replica B refused while A is running" "$b1"
[ "$other" = "t" ] && ok "a different job name is independent" || bad "a different job name is independent" "$other"
[ "$b2" = "t" ] && ok "replica B obtains the lock after A committed" || bad "replica B obtains the lock after A committed" "$b2"
# crash: holder's connection is terminated; lock must be released without an explicit unlock
( psql -qAt -c "BEGIN" -c "$(LOCK crash-job)" -c "SELECT pg_sleep(30)" > $T/c.out 2>&1 ) &
sleep 1.5
held=$(psql -qAt -c "BEGIN" -c "$(LOCK crash-job)" -c "ROLLBACK" | grep -E '^(t|f)$' | head -1)
psql -qAt -c "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE query LIKE '%pg_sleep(30)%' AND pid <> pg_backend_pid()" >/dev/null
sleep 1
freed=$(psql -qAt -c "BEGIN" -c "$(LOCK crash-job)" -c "ROLLBACK" | grep -E '^(t|f)$' | head -1)
[ "$held" = "f" ] && ok "lock held while the holder is alive" || bad "lock held while the holder is alive" "$held"
[ "$freed" = "t" ] && ok "lock released when the holder's connection dies" || bad "lock released when the holder's connection dies" "$freed"
# many concurrent replicas: exactly one wins
for i in 1 2 3 4 5 6; do ( psql -qAt -c "BEGIN" -c "$(LOCK race)" -c "SELECT pg_sleep(2)" -c "COMMIT" 2>&1 | grep -E '^(t|f)$' | head -1 > $T/r$i.out ) & done
wait
wins=$(cat $T/r*.out | grep -c '^t$')
[ "$wins" = "1" ] && ok "6 simultaneous replicas: exactly one runs the job" || bad "6 simultaneous replicas: exactly one runs the job" "wins=$wins"
rm -rf $T
echo "cluster-lock: passed=$pass failed=$fail"
[ $fail -eq 0 ]
