#!/usr/bin/env bash
# Verifies, against a REAL PostgreSQL, (1) the platform schemas' own guarantees (immutability, constraints, gapless and
# concurrent numbering) and (2) that every SQL statement the Jdbc* repositories issue is valid for the migrated schema
# (PREPARE: parse + analyse + type-check; statements are not executed with data).
# Usage: ./platform.sh [path-to-compiled-classes-root, default /tmp/avb]   (run standin/build.sh first for part 2)
set -u
DB=av_platform${DB_SUFFIX:-}
HERE="$(cd "$(dirname "$0")" && pwd)"; MIG="$HERE/../src/main/resources/db/migration"
CLS="${1:-/tmp/avb}"   # directory holding sql.tsv (written by capture-sql.sh)
export PGDATABASE=postgres
psql -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB" || exit 2
export PGDATABASE=$DB
for m in audit masterdata numbering iam org config documents fi mm src migration mail ops; do
  for f in $(ls "$MIG/$m"/V*.sql | sort -V); do psql -q -v ON_ERROR_STOP=1 -f "$f" >/dev/null || { echo "migration failed: $f"; exit 2; }; done
done
pass=0; fail=0
ok()   { echo "PASS  $1"; pass=$((pass+1)); }
bad()  { echo "FAIL  $1"; echo "      $2"; fail=$((fail+1)); }
expect_ok()   { out=$(psql -q -v ON_ERROR_STOP=1 -c "$2" 2>&1) && ok "$1" || bad "$1" "$out"; }
expect_fail() { out=$(psql -q -v ON_ERROR_STOP=1 -c "$3" 2>&1) && bad "$1 (was accepted!)" "" || { echo "$out" | grep -qi "$2" && ok "$1" || bad "$1" "wrong error: $out"; }; }
val() { psql -qAt -c "$1"; }

# ---- audit ----
expect_ok   "audit: insert event" "INSERT INTO audit.event (at,actor,module,action) VALUES (now(),'u','iam','X')"
expect_fail "audit: update refused" "append-only" "UPDATE audit.event SET actor='z'"
expect_fail "audit: delete refused" "append-only" "DELETE FROM audit.event"
expect_fail "audit: truncate refused" "append-only" "TRUNCATE audit.event"
expect_fail "audit: empty actor refused" "check" "INSERT INTO audit.event (at,actor,module,action) VALUES (now(),'','iam','X')"

# ---- numbering ----
expect_ok   "numbering: seeded BP range formats" "SELECT 1 WHERE numbering.next_number('BUSINESS_PARTNER') = 'BP00000001'"
psql -q -c "INSERT INTO numbering.number_range (object_key,scope,fiscal_year,prefix,pad_length,next_value,max_value) VALUES ('T1','*',0,'T-',3,1,3),('T2','*',0,'',4,1,10),('T3','*',0,'',4,1,10)" 
psql -q -c "UPDATE numbering.number_range SET active=false WHERE object_key='T3'"
expect_fail "numbering: unknown range" "No number range" "SELECT numbering.next_number('NOPE')"
expect_fail "numbering: inactive range" "inactive" "SELECT numbering.next_number('T3')"
r=$(val "SELECT numbering.next_number('T1')||','||numbering.next_number('T1')||','||numbering.next_number('T1')")
[ "$r" = "T-001,T-002,T-003" ] && ok "numbering: sequence T-001..T-003" || bad "numbering: sequence" "$r"
expect_fail "numbering: exhausted" "exhausted" "SELECT numbering.next_number('T1')"
expect_fail "numbering: next beyond max+1 refused" "check" "UPDATE numbering.number_range SET next_value=99 WHERE object_key='T1'"
expect_fail "numbering: bad object key" "check" "INSERT INTO numbering.number_range (object_key) VALUES ('lower')"
expect_fail "numbering: duplicate range" "unique" "INSERT INTO numbering.number_range (object_key) VALUES ('T1')"
# rollback gives the number back (gapless)
psql -q -c "BEGIN; SELECT numbering.next_number('T2'); ROLLBACK;" >/dev/null
r=$(val "SELECT numbering.next_number('T2')"); [ "$r" = "0001" ] && ok "numbering: rolled-back number is reused (gapless)" || bad "numbering: rollback" "$r"
# concurrency: 8 sessions x 10 draws on a fresh wide range -> 80 distinct, contiguous numbers
psql -q -c "INSERT INTO numbering.number_range (object_key,scope,fiscal_year,prefix,pad_length,next_value,max_value) VALUES ('CONC','*',0,'',6,1,1000)"
for s in 1 2 3 4 5 6 7 8; do
  ( for i in $(seq 10); do psql -qAt -c "SELECT numbering.next_number('CONC')"; done > /tmp/av_conc${DB_SUFFIX:-}_$s.txt ) &
done; wait
total=$(cat /tmp/av_conc${DB_SUFFIX:-}_*.txt | wc -l); distinct=$(cat /tmp/av_conc${DB_SUFFIX:-}_*.txt | sort -u | wc -l); mx=$(cat /tmp/av_conc${DB_SUFFIX:-}_*.txt | sort | tail -1)
rm -f /tmp/av_conc${DB_SUFFIX:-}_*.txt
[ "$total" = 80 ] && [ "$distinct" = 80 ] && [ "$mx" = 000080 ] && ok "numbering: 8 concurrent sessions x 10 -> 80 distinct contiguous numbers" || bad "numbering: concurrency" "total=$total distinct=$distinct max=$mx"

# ---- config ----
I="INSERT INTO config.config_item (key,scope,version,status,value,created_by,created_at,activated_by,activated_at)"
expect_ok   "config: insert ACTIVE v1" "$I VALUES ('ai.provider','*',1,'ACTIVE','\"stub\"','u',now(),'u',now())"
expect_ok   "config: insert DRAFT v2" "$I VALUES ('ai.provider','*',2,'DRAFT','\"x\"','u',now(),NULL,NULL)"
expect_fail "config: second ACTIVE refused" "unique" "$I VALUES ('ai.provider','*',3,'ACTIVE','\"y\"','u',now(),'u',now())"
expect_fail "config: second DRAFT refused" "unique" "$I VALUES ('ai.provider','*',3,'DRAFT','\"y\"','u',now(),NULL,NULL)"
expect_fail "config: ACTIVE without activation time refused" "check" "$I VALUES ('a.b','*',1,'ACTIVE','1','u',now(),NULL,NULL)"
expect_fail "config: bad key refused" "check" "$I VALUES ('BAD','*',1,'DRAFT','1','u',now(),NULL,NULL)"
expect_fail "config: value immutable" "immutable" "UPDATE config.config_item SET value='\"z\"' WHERE key='ai.provider' AND version=1"
expect_fail "config: delete refused" "never deleted" "DELETE FROM config.config_item WHERE version=2"
expect_fail "config: ACTIVE cannot become DRAFT" "superseded" "UPDATE config.config_item SET status='DRAFT',activated_at=NULL WHERE version=1"
expect_ok   "config: activate flow (supersede v1, activate v2)" "BEGIN; UPDATE config.config_item SET status='SUPERSEDED' WHERE key='ai.provider' AND version=1; UPDATE config.config_item SET status='ACTIVE',activated_by='u',activated_at=now() WHERE key='ai.provider' AND version=2; COMMIT"
expect_fail "config: SUPERSEDED is final" "final" "UPDATE config.config_item SET status='ACTIVE' WHERE version=1"

# ---- iam ----
U="11111111-1111-1111-1111-111111111111"
expect_ok   "iam: insert local user" "INSERT INTO iam.app_user (id,username,display_name,password_hash,auth_source,created_at) VALUES ('$U','alice','Alice','h','LOCAL',now())"
expect_fail "iam: duplicate username" "unique" "INSERT INTO iam.app_user (id,username,display_name,password_hash,auth_source,created_at) VALUES (gen_random_uuid(),'alice','A2','h','LOCAL',now())"
expect_fail "iam: LOCAL user needs a password hash" "check" "INSERT INTO iam.app_user (id,username,display_name,auth_source,created_at) VALUES (gen_random_uuid(),'bob','B','LOCAL',now())"
expect_ok   "iam: OIDC user without password" "INSERT INTO iam.app_user (id,username,display_name,auth_source,created_at) VALUES (gen_random_uuid(),'carol','C','OIDC',now())"
expect_fail "iam: bad username" "check" "INSERT INTO iam.app_user (id,username,display_name,password_hash,auth_source,created_at) VALUES (gen_random_uuid(),'Bad Name','B','h','LOCAL',now())"
expect_fail "iam: malformed permission code" "check" "INSERT INTO iam.permission VALUES ('fi.read','fi','x')"
expect_ok   "iam: permission + role + grant" "INSERT INTO iam.permission VALUES ('fi.account.read','fi','x'); INSERT INTO iam.role (code,name) VALUES ('VIEWER','Viewer'); INSERT INTO iam.role_permission VALUES ('VIEWER','fi.account.read'); INSERT INTO iam.user_role VALUES ('$U','VIEWER')"
expect_fail "iam: grant of unknown permission (FK)" "foreign key" "INSERT INTO iam.role_permission VALUES ('VIEWER','fi.nothing.read')"
expect_fail "iam: bad scope type (malformed name; any upper-case dimension is allowed since iam V5)" "check" "INSERT INTO iam.user_scope VALUES ('$U','region 1','x')"
expect_ok   "iam: extra scope dimension (iam V5)" "INSERT INTO iam.user_scope VALUES ('$U','COST_CENTRE','CC1')"
expect_ok   "iam: deleting a role cascades grants and assignments" "DELETE FROM iam.role WHERE code='VIEWER'"
[ "$(val "SELECT count(*) FROM iam.role_permission")" = 0 ] && [ "$(val "SELECT count(*) FROM iam.user_role")" = 0 ] && ok "iam: cascade left no orphans" || bad "iam: cascade" ""

# ---- org ----
expect_ok   "org: company, plant, sloc, cc, pc" "INSERT INTO org.company_code (code,name,country,currency) VALUES ('1000','Demo','IN','INR'); INSERT INTO org.plant (code,company_code,name,country) VALUES ('1010','1000','P','IN'); INSERT INTO org.storage_location VALUES ('1010','0001','S'); INSERT INTO org.cost_centre (code,company_code,name) VALUES ('CC1','1000','C'); INSERT INTO org.profit_centre (code,company_code,name) VALUES ('PC1','1000','P')"
expect_fail "org: plant needs an existing company (FK)" "foreign key" "INSERT INTO org.plant (code,company_code,name,country) VALUES ('1020','9999','P','IN')"
expect_fail "org: company currency format" "check" "INSERT INTO org.company_code (code,name,country,currency) VALUES ('2000','X','IN','inr')"
expect_fail "org: company with plants cannot be deleted" "foreign key" "DELETE FROM org.company_code WHERE code='1000'"

# ---- masterdata ----
expect_ok   "masterdata: partner with role" "INSERT INTO masterdata.business_partner (number,kind,name,country,created_at,created_by,updated_at,updated_by) VALUES ('BP1','ORGANISATION','Acme','IN',now(),'u',now(),'u'); INSERT INTO masterdata.business_partner_role VALUES ('BP1','CUSTOMER')"
expect_fail "masterdata: bad partner role" "check" "INSERT INTO masterdata.business_partner_role VALUES ('BP1','ALIEN')"
expect_fail "masterdata: role needs partner (FK)" "foreign key" "INSERT INTO masterdata.business_partner_role VALUES ('NOPE','VENDOR')"
expect_fail "masterdata: material needs known UoM (FK)" "foreign key" "INSERT INTO masterdata.material (number,description,material_type,base_uom,created_at,created_by,updated_at,updated_by) VALUES ('M1','x','RAW','ZZ',now(),'u',now(),'u')"
expect_ok   "masterdata: material with seeded UoM" "INSERT INTO masterdata.material (number,description,material_type,base_uom,created_at,created_by,updated_at,updated_by) VALUES ('M1','x','RAW','KG',now(),'u',now(),'u')"
expect_fail "masterdata: currency minor units range" "check" "INSERT INTO masterdata.currency VALUES ('XXX','x',9)"

# ---- src (sourcing depth, V2) ----
ins() { echo "INSERT INTO src.record (kind,number,status,data,created_by,created_at,updated_by,updated_at) VALUES ('$1','$2','$3','$4'::jsonb,'u',now(),'u',now())"; }
expect_ok   "src: portal account" "$(ins PORTALACCT PA-1 PENDING '{"username":"sup1","vendor":"V1"}')"
expect_fail "src: portal login name is unique" "duplicate key" "$(ins PORTALACCT PA-2 PENDING '{"username":"sup1","vendor":"V2"}')"
expect_ok   "src: supplier profile" "$(ins SUPPROFILE SP-1 PENDING '{"vendor":"V1"}')"
expect_fail "src: one profile per vendor" "duplicate key" "$(ins SUPPROFILE SP-2 PENDING '{"vendor":"V1"}')"
expect_ok   "src: current scorecard" "$(ins SCORECARD SC-1 CURRENT '{"vendor":"V1"}')"
expect_fail "src: one current scorecard per vendor" "duplicate key" "$(ins SCORECARD SC-2 CURRENT '{"vendor":"V1"}')"
expect_ok   "src: superseded scorecards may repeat" "$(ins SCORECARD SC-3 SUPERSEDED '{"vendor":"V1"}')"
expect_ok   "src: portal invoice" "$(ins PORTALINV PI-1 SUBMITTED '{"vendor":"V1","invoiceNumber":"INV-9","po":"P1"}')"
expect_fail "src: supplier invoice number once per vendor" "duplicate key" "$(ins PORTALINV PI-2 SUBMITTED '{"vendor":"V1","invoiceNumber":"INV-9","po":"P1"}')"
expect_ok   "src: same invoice number for another vendor" "$(ins PORTALINV PI-3 SUBMITTED '{"vendor":"V2","invoiceNumber":"INV-9","po":"P2"}')"
expect_ok   "src: rejected invoice may be sent again" "UPDATE src.record SET status='REJECTED' WHERE number='PI-1'; $(ins PORTALINV PI-4 SUBMITTED '{"vendor":"V1","invoiceNumber":"INV-9","po":"P1"}')"
expect_ok   "src: auction bid recorded" "$(ins AUCBID AB-1 RECORDED '{"auction":"AU-1","vendor":"V1","price":100}')"
expect_fail "src: auction bid cannot be changed" "never changed" "UPDATE src.record SET data='{}' WHERE number='AB-1'"
expect_fail "src: auction bid cannot be deleted" "never changed" "DELETE FROM src.record WHERE number='AB-1'"

# ---- Jdbc* SQL validity (PREPARE against the migrated schema) ----
if [ -f "$CLS/sql.tsv" ]; then
  n=0; bads=0
  while IFS=$'\t' read -r label sql; do
    [ -z "$sql" ] && continue
    n=$((n+1))
    pg=$(python3 -c 'import sys;s=sys.argv[1];i=0;o=[]
for ch in s:
    if ch=="?": i+=1;o.append("$%d"%i)
    else: o.append(ch)
print("".join(o))' "$sql")
    out=$(psql -q -v ON_ERROR_STOP=1 -c "PREPARE s$n AS $pg" 2>&1) || { bads=$((bads+1)); bad "PREPARE $label" "$out :: $sql"; }
  done < "$CLS/sql.tsv"
  [ "$bads" = 0 ] && ok "all $n captured Jdbc* statements PREPARE against the migrated schema" || true
else
  echo "SKIP  Jdbc SQL check: $CLS/sql.tsv not found (run SqlCapture, see standin/README in STATUS.md)"
fi
echo; echo "passed=$pass failed=$fail"; [ "$fail" = 0 ]
