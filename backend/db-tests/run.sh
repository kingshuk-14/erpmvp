#!/usr/bin/env bash
# Verifies the ledger invariants enforced by the PostgreSQL schema itself.
# Usage:  ./run.sh            (creates and drops a scratch database "av_invariants")
# Needs psql and a reachable server; set PGHOST / PGPORT / PGUSER (and PGPASSWORD) as usual.
set -u
DB=av_invariants${DB_SUFFIX:-}
HERE="$(cd "$(dirname "$0")" && pwd)"
export PGDATABASE=postgres
psql -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB" || exit 2
export PGDATABASE=$DB
psql -q -v ON_ERROR_STOP=1 -f "$HERE/../src/main/resources/db/migration/fi/V1__finance_core.sql" || exit 2
# The tests below use unqualified names; the application uses fi.* names. Trigger functions pin their own search_path,
# which the last check proves by posting with a DIFFERENT session search_path.
export PGOPTIONS="-c search_path=fi"

psql -q -v ON_ERROR_STOP=1 <<'SQL' || exit 2
INSERT INTO account (code,name,type,is_group) VALUES ('160000','Cash and bank','ASSET',true),('310000','Share capital','EQUITY',true);
INSERT INTO account (code,name,type,parent_code,ind_as_line,gaap_line) VALUES
 ('160200','Bank','ASSET','160000','CASH','G_CASH'),
 ('310100','Share capital','EQUITY','310000','EQ_SHARE_CAP','G_COMMON');
INSERT INTO account (code,name,type,parent_code,active,ind_as_line,gaap_line) VALUES
 ('160300','Old FD','ASSET','160000',false,'OTHER_BANK','G_OTHER_CA');
INSERT INTO fiscal_period VALUES ('2026-10',2026,'CLOSED'),('2026-11',2026,'OPEN');
SQL

pass=0; fail=0
ok()   { echo "PASS  $1"; pass=$((pass+1)); }
bad()  { echo "FAIL  $1"; echo "      $2"; fail=$((fail+1)); }
entry() { # number date period type reversal_of
  echo "INSERT INTO journal_entry (seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash,reversal_of)
        VALUES ($6,'$1','$2','$3',2026,'${4:-STANDARD}','ALL','test','t',now(),'p','h',${5:-NULL});"
}
line() { echo "INSERT INTO journal_line (entry_number,line_no,account_code,debit,credit) VALUES ('$1',$2,'$3',$4,$5);"; }
expect_ok()   { out=$(psql -q -v ON_ERROR_STOP=1 -c "$2" 2>&1) && ok "$1" || bad "$1" "$out"; }
expect_fail() { out=$(psql -q -v ON_ERROR_STOP=1 -c "$3" 2>&1) && bad "$1 (was accepted!)" "" || { echo "$out" | grep -qi "$2" && ok "$1" || bad "$1" "wrong error: $out"; }; }
tx() { echo "BEGIN; $*; COMMIT;"; }

expect_ok   "balanced entry commits" "$(tx "$(entry E1 2026-11-05 2026-11 STANDARD NULL 1)" "$(line E1 1 160200 1000 0)" "$(line E1 2 310100 0 1000)")"
expect_fail "unbalanced entry rejected at commit" "out of balance" "$(tx "$(entry E2 2026-11-05 2026-11 STANDARD NULL 2)" "$(line E2 1 160200 1000 0)" "$(line E2 2 310100 0 999)")"
expect_fail "single-line entry rejected" "at least two lines" "$(tx "$(entry E3 2026-11-05 2026-11 STANDARD NULL 3)" "$(line E3 1 160200 1000 0)")"
expect_fail "entry with no lines rejected" "at least two lines" "$(tx "$(entry E4 2026-11-05 2026-11 STANDARD NULL 4)")"
expect_fail "line with debit and credit rejected" "one_side_only" "$(tx "$(entry E5 2026-11-05 2026-11 STANDARD NULL 5)" "$(line E5 1 160200 5 5)")"
expect_fail "zero-amount line rejected" "one_side_only" "$(tx "$(entry E6 2026-11-05 2026-11 STANDARD NULL 6)" "$(line E6 1 160200 0 0)")"
expect_fail "negative amount rejected" "check constraint" "$(tx "$(entry E7 2026-11-05 2026-11 STANDARD NULL 7)" "$(line E7 1 160200 -5 0)")"
expect_fail "group account rejected" "group account" "$(tx "$(entry E8 2026-11-05 2026-11 STANDARD NULL 8)" "$(line E8 1 160000 10 0)" "$(line E8 2 310100 0 10)")"
expect_fail "inactive account rejected" "inactive" "$(tx "$(entry E9 2026-11-05 2026-11 STANDARD NULL 9)" "$(line E9 1 160300 10 0)" "$(line E9 2 310100 0 10)")"
expect_fail "unknown account rejected" "does not exist\|foreign key" "$(tx "$(entry E10 2026-11-05 2026-11 STANDARD NULL 10)" "$(line E10 1 999999 10 0)" "$(line E10 2 310100 0 10)")"
expect_fail "closed period rejected" "is closed" "$(tx "$(entry E11 2026-10-05 2026-10 STANDARD NULL 11)" "$(line E11 1 160200 10 0)" "$(line E11 2 310100 0 10)")"
expect_fail "missing period rejected" "does not exist\|foreign key" "$(tx "$(entry E12 2030-01-05 2030-01 STANDARD NULL 12)")"
expect_fail "date/period mismatch rejected" "does not belong" "$(tx "$(entry E13 2026-12-05 2026-11 STANDARD NULL 13)" "$(line E13 1 160200 10 0)" "$(line E13 2 310100 0 10)")"
expect_fail "UPDATE of posted entry rejected" "immutable" "UPDATE journal_entry SET narration='changed' WHERE number='E1'"
expect_fail "UPDATE of posted line rejected" "immutable" "UPDATE journal_line SET debit=1 WHERE entry_number='E1'"
expect_fail "DELETE of posted line rejected" "immutable" "DELETE FROM journal_line WHERE entry_number='E1'"
expect_fail "TRUNCATE rejected" "immutable" "TRUNCATE journal_line"
expect_fail "late unbalanced line on existing entry rejected" "out of balance" "$(tx "$(line E1 3 160200 50 0)")"
expect_fail "reversal type needs a link" "reversal_link" "$(tx "$(entry E14 2026-11-06 2026-11 REVERSAL NULL 14)" "$(line E14 1 160200 0 1000)" "$(line E14 2 310100 1000 0)")"
expect_ok   "reversal with link commits" "$(tx "$(entry RV1 2026-11-06 2026-11 REVERSAL "'E1'" 15)" "$(line RV1 1 160200 0 1000)" "$(line RV1 2 310100 1000 0)")"
expect_fail "second reversal of same entry rejected" "unique\|duplicate" "$(tx "$(entry RV2 2026-11-06 2026-11 REVERSAL "'E1'" 16)" "$(line RV2 1 160200 0 1000)" "$(line RV2 2 310100 1000 0)")"
psql -q -c "INSERT INTO audit_log (at,username,action,detail) VALUES (now(),'t','TEST','row')"
expect_fail "audit log is append-only" "immutable" "UPDATE audit_log SET detail='x'"

# trigger functions must not depend on the caller's search_path
out=$(PGOPTIONS="-c search_path=public" psql -q -v ON_ERROR_STOP=1 -c "BEGIN; INSERT INTO fi.journal_entry (seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash) VALUES (20,'E20','2026-11-07','2026-11',2026,'STANDARD','ALL','t','t',now(),'p','h'); INSERT INTO fi.journal_line (entry_number,line_no,account_code,debit,credit) VALUES ('E20',1,'160200',7,0),('E20',2,'310100',0,8); COMMIT;" 2>&1) && bad "unbalanced entry accepted under another search_path" "" || { echo "$out" | grep -qi "out of balance" && ok "guards work under a different session search_path" || bad "guards under other search_path" "$out"; }

# after all the rejected attempts only the two good entries must exist
n=$(psql -Atc "SELECT count(*) FROM journal_entry"); [ "$n" = "2" ] && ok "only committed entries persisted ($n)" || bad "unexpected entry count" "$n"

export PGDATABASE=postgres; psql -qc "DROP DATABASE $DB"
echo; echo "passed=$pass failed=$fail"; [ $fail -eq 0 ]
