#!/usr/bin/env bash
# Phase 1 database checks against a REAL PostgreSQL:
#  A. a Phase-0 database (migration V1 with data) upgrades to V2 without losing or altering any posted value
#  B. the new invariants of V2 (companies, currencies, reconciliation accounts, sub-ledger, determination, year end, document links)
# Usage: ./fi-v2.sh   (creates and drops the scratch database "av_fi_v2")
set -u
DB=av_fi_v2${DB_SUFFIX:-}
HERE="$(cd "$(dirname "$0")" && pwd)"; MIG="$HERE/../src/main/resources/db/migration"
export PGDATABASE=postgres
psql -qc "DROP DATABASE IF EXISTS $DB" -c "CREATE DATABASE $DB" || exit 2
export PGDATABASE=$DB
pass=0; fail=0
ok()   { echo "PASS  $1"; pass=$((pass+1)); }
bad()  { echo "FAIL  $1"; echo "      $2"; fail=$((fail+1)); }
expect_ok()   { out=$(psql -q -v ON_ERROR_STOP=1 -c "$2" 2>&1) && ok "$1" || bad "$1" "$out"; }
expect_fail() { out=$(psql -q -v ON_ERROR_STOP=1 -c "$3" 2>&1) && bad "$1 (was accepted!)" "" || { echo "$out" | grep -qi "$2" && ok "$1" || bad "$1" "wrong error: $out"; }; }
val() { psql -qAt -c "$1"; }
tx() { echo "BEGIN; $*; COMMIT;"; }
apply() { psql -q -v ON_ERROR_STOP=1 -f "$1" >/dev/null 2>&1 || { echo "migration failed: $1"; psql -q -v ON_ERROR_STOP=1 -f "$1" 2>&1 | tail -3; exit 2; }; }

# =============================== A. upgrade of Phase-0 data ===============================
apply "$MIG/audit/V1__audit.sql"; apply "$MIG/masterdata/V1__masterdata.sql"; apply "$MIG/masterdata/V2__exchange_rate.sql"
apply "$MIG/fi/V1__finance_core.sql"
psql -q -v ON_ERROR_STOP=1 <<'SQL' || exit 2
SET search_path = fi;
BEGIN;
INSERT INTO account (code,name,type,is_group) VALUES ('150000','Receivables','ASSET',true),('160000','Cash and bank','ASSET',true),('220000','Payables','LIABILITY',true),
  ('310000','Share capital','EQUITY',true),('320000','Reserves','EQUITY',true),('410000','Revenue','INCOME',true),('520000','Employee cost','EXPENSE',true);
INSERT INTO account (code,name,type,parent_code,ind_as_line,gaap_line) VALUES
 ('150100','Trade receivables','ASSET','150000','TRADE_REC','G_AR'),
 ('160200','Bank','ASSET','160000','CASH','G_CASH'),
 ('220100','Trade payables','LIABILITY','220000','TRADE_PAY','G_AP'),
 ('310100','Share capital','EQUITY','310000','EQ_SHARE_CAP','G_COMMON'),
 ('320200','Retained earnings','EQUITY','320000','EQ_RE','G_RE'),
 ('410100','Revenue','INCOME','410000','REV_OPS','G_REV'),
 ('520100','Salaries','EXPENSE','520000','EMP_COST','G_OPEX');
INSERT INTO fiscal_period VALUES ('2026-04',2026,'CLOSED'),('2026-05',2026,'OPEN'),('2026-06',2026,'OPEN');
INSERT INTO journal_entry (seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash) VALUES
  (1,'JV/26-27/000001','2026-05-05','2026-05',2026,'STANDARD','ALL','capital','phase0',now(),'GENESIS','h1');
INSERT INTO journal_line (entry_number,line_no,account_code,debit,credit,memo) VALUES ('JV/26-27/000001',1,'160200',1000000,0,'m'),('JV/26-27/000001',2,'310100',0,1000000,'m');
INSERT INTO journal_entry (seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash) VALUES
  (2,'JV/26-27/000002','2026-05-06','2026-05',2026,'STANDARD','ALL','sale','phase0',now(),'h1','h2');
INSERT INTO journal_line (entry_number,line_no,account_code,debit,credit,memo) VALUES ('JV/26-27/000002',1,'150100',250000,0,'m'),('JV/26-27/000002',2,'410100',0,250000,'m');
INSERT INTO journal_entry (seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash,reversal_of) VALUES
  (3,'RV/26-27/000001','2026-05-07','2026-05',2026,'REVERSAL','ALL','rev','phase0',now(),'h2','h3','JV/26-27/000002');
INSERT INTO journal_line (entry_number,line_no,account_code,debit,credit,memo) VALUES ('RV/26-27/000001',1,'150100',0,250000,'m'),('RV/26-27/000001',2,'410100',250000,0,'m');
UPDATE ledger_head SET last_seq = 3, last_hash = 'h3';
INSERT INTO number_counter (key, last_value) VALUES ('JV/26-27', 2), ('RV/26-27', 1);
INSERT INTO audit_log (at,username,action,detail) VALUES (now(),'phase0','X','legacy');
COMMIT;
SQL
before=$(psql -qAt -c "SELECT md5(string_agg(entry_number||line_no||account_code||debit||credit||memo, '|' ORDER BY entry_number,line_no)) FROM fi.journal_line")
hashes=$(psql -qAt -c "SELECT string_agg(number||hash||prev_hash, '|' ORDER BY seq) FROM fi.journal_entry")
apply "$MIG/fi/V2__multi_entity.sql"
after=$(psql -qAt -c "SELECT md5(string_agg(entry_number||line_no||account_code||debit||credit||memo, '|' ORDER BY entry_number,line_no)) FROM fi.journal_line")
[ "$before" = "$after" ] && ok "upgrade: account, debit, credit and memo of every legacy line unchanged" || bad "upgrade: legacy lines changed" "$before vs $after"
[ "$hashes" = "$(psql -qAt -c "SELECT string_agg(number||hash||prev_hash, '|' ORDER BY seq) FROM fi.journal_entry")" ] && ok "upgrade: hashes and chain links of legacy entries unchanged" || bad "upgrade: hashes changed" ""
[ "$(val "SELECT count(*) FROM fi.journal_entry WHERE company_code='1000' AND hash_version=1 AND local_currency='INR' AND group_currency='INR'")" = 3 ] && ok "upgrade: legacy entries became company 1000, INR/INR, hash_version 1" || bad "upgrade: entry migration" ""
[ "$(val "SELECT count(*) FROM fi.journal_line WHERE company_code='1000' AND txn_currency='INR' AND txn_debit=debit AND txn_credit=credit AND group_debit=debit AND group_credit=credit AND rate=1")" = 6 ] && ok "upgrade: legacy lines back-filled (txn = local = group, rate 1)" || bad "upgrade: line backfill" ""
[ "$(val "SELECT last_seq||'/'||last_hash FROM fi.ledger_head WHERE company_code='1000'")" = "3/h3" ] && ok "upgrade: chain head moved to company 1000" || bad "upgrade: head" "$(val "SELECT * FROM fi.ledger_head")"
[ "$(val "SELECT last_value FROM fi.number_counter WHERE company_code='1000' AND key='JV/26-27'")" = 2 ] && ok "upgrade: number counters moved to company 1000 (numbering continues gaplessly)" || bad "upgrade: counters" ""
[ "$(val "SELECT count(*) FROM fi.company_account WHERE company_code='1000'")" = "$(val "SELECT count(*) FROM fi.account")" ] && ok "upgrade: every existing account assigned to company 1000" || bad "upgrade: chart assignment" ""
[ "$(val "SELECT count(*) FROM fi.fiscal_period WHERE company_code='1000'")" = 3 ] && ok "upgrade: periods belong to company 1000" || bad "upgrade: periods" ""
expect_fail "upgrade: legacy lines are immutable again" "immutable" "UPDATE fi.journal_line SET debit = 1"
expect_fail "upgrade: legacy entries are immutable" "immutable" "UPDATE fi.journal_entry SET narration = 'x'"
expect_ok   "upgrade: the next entry of company 1000 continues the old chain (seq 4)" "$(tx "INSERT INTO fi.journal_entry (company_code,seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash,local_currency,group_currency,hash_version) VALUES ('1000',4,'JV/26-27/000003','2026-05-08','2026-05',2026,'STANDARD','ALL','n','u',now(),'h3','h4','INR','INR',2);" "INSERT INTO fi.journal_line (company_code,entry_number,line_no,account_code,debit,credit,txn_currency,txn_debit,txn_credit,rate,group_debit,group_credit) VALUES ('1000','JV/26-27/000003',1,'160200',5,0,'INR',5,0,1,5,0),('1000','JV/26-27/000003',2,'310100',0,5,'INR',0,5,1,0,5);")"

# =============================== B. V2 invariants ===============================
psql -q -v ON_ERROR_STOP=1 <<'SQL' || exit 2
INSERT INTO fi.company (company_code, local_currency, group_currency) VALUES ('2000','USD','EUR'),('3000','INR','INR');
INSERT INTO fi.ledger_head (company_code,last_seq,last_hash) VALUES ('2000',0,'GENESIS'),('3000',0,'GENESIS');
INSERT INTO fi.company_account SELECT c.company_code, a.code FROM fi.company c CROSS JOIN fi.account a WHERE c.company_code IN ('2000','3000') AND NOT a.is_group;
UPDATE fi.account SET recon_type = 'AR' WHERE code = '150100';
UPDATE fi.account SET recon_type = 'AP' WHERE code = '220100';
INSERT INTO fi.fiscal_period (company_code,id,fy,status) VALUES ('2000','2026-05',2026,'OPEN'),('2000','2027-03',2026,'OPEN'),('3000','2026-05',2026,'OPEN');
SQL
E() { # company seq number date period [ccy_local ccy_group] [type] [reversal_of]
  echo "INSERT INTO fi.journal_entry (company_code,seq,number,entry_date,period_id,fy,type,scope,narration,posted_by,posted_at,prev_hash,hash,local_currency,group_currency,hash_version,reversal_of)
        VALUES ('$1',$2,'$3','$4','$5',2026,'${8:-STANDARD}','ALL','t','u',now(),'p','h','${6:-INR}','${7:-INR}',2,${9:-NULL});"
}
L() { # company entry line account debit credit [ccy txn_d txn_c rate gd gc partner]
  echo "INSERT INTO fi.journal_line (company_code,entry_number,line_no,account_code,debit,credit,txn_currency,txn_debit,txn_credit,rate,group_debit,group_credit,partner_id)
        VALUES ('$1','$2',$3,'$4',$5,$6,'${7:-INR}',${8:-$5},${9:-$6},${10:-1},${11:-$5},${12:-$6},${13:-NULL});"
}

# --- companies and numbering
expect_ok   "v2: entry in company 2000 (USD local, EUR group) with foreign txn and group amounts" "$(tx "$(E 2000 1 JV1 2026-05-10 2026-05 USD EUR)" "$(L 2000 JV1 1 160200 10000 0 USD 10000 0 1 9200 0)" "$(L 2000 JV1 2 310100 0 10000 USD 0 10000 1 0 9200)")"
expect_ok   "v2: same document number and sequence in another company" "$(tx "$(E 3000 1 JV1 2026-05-10 2026-05)" "$(L 3000 JV1 1 160200 100 0)" "$(L 3000 JV1 2 310100 0 100)")"
expect_fail "v2: duplicate number inside a company refused" "duplicate\|unique" "$(tx "$(E 3000 9 JV1 2026-05-11 2026-05)" "$(L 3000 JV1 1 160200 1 0)" "$(L 3000 JV1 2 310100 0 1)")"
expect_fail "v2: duplicate sequence inside a company refused" "duplicate\|unique" "$(tx "$(E 3000 1 JV2 2026-05-11 2026-05)" "$(L 3000 JV2 1 160200 1 0)" "$(L 3000 JV2 2 310100 0 1)")"
expect_fail "v2: company without Finance setup refused" "not set up\|foreign key" "$(tx "$(E 9999 1 JV1 2026-05-11 2026-05)")"
expect_fail "v2: entry currencies must match the company" "do not match company" "$(tx "$(E 3000 2 JV3 2026-05-11 2026-05 USD INR)" "$(L 3000 JV3 1 160200 1 0)" "$(L 3000 JV3 2 310100 0 1)")"
expect_fail "v2: period belongs to the company (3000 has no 2026-06)" "does not exist\|foreign key" "$(tx "$(E 3000 2 JV4 2026-06-11 2026-06)" "$(L 3000 JV4 1 160200 1 0)" "$(L 3000 JV4 2 310100 0 1)")"
expect_fail "v2: account must be assigned to the company" "not assigned" "$(psql -qAt -c "DELETE FROM fi.company_account WHERE company_code='3000' AND account_code='410100' RETURNING 1" >/dev/null; tx "$(E 3000 2 JV5 2026-05-11 2026-05)" "$(L 3000 JV5 1 160200 1 0)" "$(L 3000 JV5 2 410100 0 1)")"
psql -qc "INSERT INTO fi.company_account VALUES ('3000','410100')"

# --- balance in local and group currency
expect_fail "v2: out of balance in local currency" "out of balance" "$(tx "$(E 3000 2 JV6 2026-05-11 2026-05)" "$(L 3000 JV6 1 160200 10 0)" "$(L 3000 JV6 2 310100 0 9)")"
expect_fail "v2: out of balance in group currency only" "group currency" "$(tx "$(E 2000 2 JV7 2026-05-11 2026-05 USD EUR)" "$(L 2000 JV7 1 160200 100 0 USD 100 0 1 92 0)" "$(L 2000 JV7 2 310100 0 100 USD 0 100 1 0 91)")"
expect_fail "v2: transaction amounts must agree with the local side (shape check)" "amount_consistency" "$(tx "$(E 3000 2 JV8 2026-05-11 2026-05)" "$(L 3000 JV8 1 160200 10 0 INR 0 10 1 10 0)" "$(L 3000 JV8 2 310100 0 10)")"
expect_fail "v2: rate must be positive" "check" "$(tx "$(E 3000 2 JV9 2026-05-11 2026-05)" "$(L 3000 JV9 1 160200 10 0 INR 10 0 0 10 0)" "$(L 3000 JV9 2 310100 0 10)")"

# --- reconciliation accounts need a partner
expect_fail "v2: reconciliation account line without partner refused" "business partner is required" "$(tx "$(E 3000 2 JV10 2026-05-11 2026-05)" "$(L 3000 JV10 1 150100 10 0)" "$(L 3000 JV10 2 310100 0 10)")"
expect_ok   "v2: reconciliation account line with partner accepted" "$(tx "$(E 3000 2 JV11 2026-05-11 2026-05)" "$(L 3000 JV11 1 150100 10 0 INR 10 0 1 10 0 "'BP1'")" "$(L 3000 JV11 2 310100 0 10)")"
expect_fail "v2: AR recon type only on asset accounts" "account_recon_shape" "UPDATE fi.account SET recon_type='AR' WHERE code='310100'"
expect_fail "v2: recon type not on group accounts" "account_recon_shape" "UPDATE fi.account SET recon_type='AP' WHERE code='220000'"

# --- reversal uniqueness is per company
expect_ok   "v2: reversal in company 3000" "$(tx "$(E 3000 3 RV1 2026-05-12 2026-05 INR INR REVERSAL "'JV1'")" "$(L 3000 RV1 1 160200 0 100)" "$(L 3000 RV1 2 310100 100 0)")"
expect_fail "v2: second reversal of the same entry refused" "unique\|duplicate" "$(tx "$(E 3000 4 RV2 2026-05-12 2026-05 INR INR REVERSAL "'JV1'")" "$(L 3000 RV2 1 160200 0 100)" "$(L 3000 RV2 2 310100 100 0)")"
expect_ok   "v2: a CLOSING entry type exists" "$(tx "$(E 3000 5 YE1 2026-05-31 2026-05 INR INR CLOSING)" "$(L 3000 YE1 1 160200 0 7)" "$(L 3000 YE1 2 310100 7 0)")"
expect_fail "v2: posted values stay immutable (company 3000 line)" "immutable" "UPDATE fi.journal_line SET debit = 99 WHERE company_code='3000'"

# --- sub-ledger
psql -q -c "INSERT INTO fi.clearing (company_code,subledger,partner_id,kind,cleared_at,cleared_by) VALUES ('3000','AR','BP1','MANUAL',now(),'u')"
expect_ok   "v2: open item for the receivable line" "INSERT INTO fi.open_item (company_code,subledger,partner_id,entry_number,line_no,account_code,item_date,currency,amount_txn,amount_local,residual_txn,residual_local) VALUES ('3000','AR','BP1','JV11',1,'150100','2026-05-11','INR',10,10,10,10)"
expect_fail "v2: one open item per journal line" "unique\|duplicate" "INSERT INTO fi.open_item (company_code,subledger,partner_id,entry_number,line_no,account_code,item_date,currency,amount_txn,amount_local,residual_txn,residual_local) VALUES ('3000','AR','BP1','JV11',1,'150100','2026-05-11','INR',10,10,10,10)"
expect_fail "v2: open item must point to a real journal line" "foreign key" "INSERT INTO fi.open_item (company_code,subledger,partner_id,entry_number,line_no,account_code,item_date,currency,amount_txn,amount_local,residual_txn,residual_local) VALUES ('3000','AR','BP1','NOPE',1,'150100','2026-05-11','INR',10,10,10,10)"
expect_fail "v2: residual cannot exceed the amount" "residual_shape" "UPDATE fi.open_item SET residual_txn = 11, residual_local = 11"
expect_fail "v2: residual cannot change sign" "residual_shape" "UPDATE fi.open_item SET residual_txn = -1, residual_local = -1"
expect_fail "v2: cleared item needs zero residual and a clearing" "residual_shape" "UPDATE fi.open_item SET status='CLEARED', residual_txn=0, residual_local=0"
expect_ok   "v2: clearing an item" "UPDATE fi.open_item SET status='CLEARED', residual_txn=0, residual_local=0, clearing_id=(SELECT id FROM fi.clearing LIMIT 1)"
expect_fail "v2: clearing kind is restricted" "check" "INSERT INTO fi.clearing (company_code,subledger,partner_id,kind,cleared_at,cleared_by) VALUES ('3000','AR','BP1','WHATEVER',now(),'u')"

# --- determination
expect_ok   "v2: nine posting events seeded" "SELECT 1 WHERE (SELECT count(*) FROM fi.posting_event) = 9"
expect_ok   "v2: determination rule" "INSERT INTO fi.determination_rule (event_code,account_key,account_code,created_at,created_by) VALUES ('GR_FOR_PO','INVENTORY','160200',now(),'u')"
expect_fail "v2: the same rule key twice is refused (no ties)" "unique\|duplicate" "INSERT INTO fi.determination_rule (event_code,account_key,account_code,created_at,created_by) VALUES ('GR_FOR_PO','INVENTORY','310100',now(),'u')"
expect_ok   "v2: a more specific rule (material group) is a different key" "INSERT INTO fi.determination_rule (event_code,account_key,material_group,account_code,created_at,created_by) VALUES ('GR_FOR_PO','INVENTORY','FG','310100',now(),'u')"
expect_fail "v2: rule needs an existing account" "foreign key" "INSERT INTO fi.determination_rule (event_code,account_key,account_code,created_at,created_by) VALUES ('GR_FOR_PO','GR_IR_CLEARING','999999',now(),'u')"
expect_fail "v2: rule needs an existing event" "foreign key" "INSERT INTO fi.determination_rule (event_code,account_key,account_code,created_at,created_by) VALUES ('NOPE_EVENT','X1','160200',now(),'u')"
expect_fail "v2: empty dimension refused" "check" "INSERT INTO fi.determination_rule (event_code,account_key,plant,account_code,created_at,created_by) VALUES ('GR_FOR_PO','OTHER_KEY','','160200',now(),'u')"

# --- source register (idempotency) and flow
expect_ok   "v2: posting_ref registers a business document" "INSERT INTO fi.posting_ref (company_code,source_module,source_type,source_id,business_event,entry_number,posted_by,posted_at) VALUES ('3000','mm','MM_GR','5000001','GR_FOR_PO','JV1','u',now())"
expect_fail "v2: the same business document cannot be posted twice for the same event" "unique\|duplicate" "INSERT INTO fi.posting_ref (company_code,source_module,source_type,source_id,business_event,entry_number,posted_by,posted_at) VALUES ('3000','mm','MM_GR','5000001','GR_FOR_PO','JV11','u',now())"
expect_fail "v2: posting_ref is insert-only" "immutable" "UPDATE fi.posting_ref SET posted_by='x'"
expect_fail "v2: posting_ref must point to an FI document" "foreign key" "INSERT INTO fi.posting_ref (company_code,source_module,source_type,source_id,business_event,entry_number,posted_by,posted_at) VALUES ('3000','mm','MM_GR','5000002','GR_FOR_PO','NOPE','u',now())"

# --- year end
expect_ok   "v2: year-end close record" "INSERT INTO fi.fiscal_year_close (company_code,fy,closed_at,closed_by,retained_earnings_account) VALUES ('3000',2026,now(),'u','320200')"
expect_ok   "v2: carry-forward row" "INSERT INTO fi.carry_forward VALUES ('3000',2026,'IND_AS','160200',100,0)"
expect_fail "v2: carry-forward row needs exactly one side" "check" "INSERT INTO fi.carry_forward VALUES ('3000',2026,'US_GAAP','160200',100,100)"
expect_fail "v2: carry-forward needs a closed year" "foreign key" "INSERT INTO fi.carry_forward VALUES ('3000',2030,'IND_AS','160200',1,0)"
expect_fail "v2: year-end records are immutable" "immutable" "UPDATE fi.fiscal_year_close SET closed_by='x'"
expect_fail "v2: carry-forward is immutable" "immutable" "DELETE FROM fi.carry_forward"
expect_ok   "v2: a period of an open year can be closed and reopened" "UPDATE fi.fiscal_period SET status='CLOSED' WHERE company_code='2000' AND id='2026-05'; UPDATE fi.fiscal_period SET status='OPEN' WHERE company_code='2000' AND id='2026-05'"
expect_ok   "v2: close a period of the closed year 3000/2026" "UPDATE fi.fiscal_period SET status='CLOSED' WHERE company_code='3000' AND id='2026-05'"
expect_fail "v2: a period of a closed fiscal year cannot be reopened" "closed for good" "UPDATE fi.fiscal_period SET status='OPEN' WHERE company_code='3000' AND id='2026-05'"

# --- exchange rates and document links (platform schemas)
apply "$MIG/documents/V1__document_link.sql"
expect_ok   "masterdata: exchange rate" "INSERT INTO masterdata.exchange_rate (from_currency,to_currency,valid_from,rate,created_at,created_by) VALUES ('USD','INR','2026-04-01',83.25,now(),'u')"
expect_fail "masterdata: a rate is history, no overwrite" "are history" "UPDATE masterdata.exchange_rate SET rate = 1"
expect_fail "masterdata: same rate twice" "unique\|duplicate" "INSERT INTO masterdata.exchange_rate (from_currency,to_currency,valid_from,rate,created_at,created_by) VALUES ('USD','INR','2026-04-01',84,now(),'u')"
expect_fail "masterdata: rate must be positive" "check" "INSERT INTO masterdata.exchange_rate (from_currency,to_currency,valid_from,rate,created_at,created_by) VALUES ('USD','INR','2026-05-01',0,now(),'u')"
expect_fail "masterdata: unknown currency" "foreign key" "INSERT INTO masterdata.exchange_rate (from_currency,to_currency,valid_from,rate,created_at,created_by) VALUES ('USD','ZZZ','2026-05-01',1,now(),'u')"
expect_fail "masterdata: currencies must differ" "check" "INSERT INTO masterdata.exchange_rate (from_currency,to_currency,valid_from,rate,created_at,created_by) VALUES ('USD','USD','2026-05-01',1,now(),'u')"
DL="INSERT INTO documents.document_link (source_type,source_id,target_type,target_id,kind,company_code,created_at,created_by)"
expect_ok   "documents: link" "$DL VALUES ('MM_PO','1','MM_GR','2','FOLLOW_ON','1000',now(),'u')"
expect_fail "documents: same link twice" "unique\|duplicate" "$DL VALUES ('MM_PO','1','MM_GR','2','FOLLOW_ON','1000',now(),'u')"
expect_fail "documents: link to itself" "check" "$DL VALUES ('MM_PO','1','MM_PO','1','FOLLOW_ON','1000',now(),'u')"
expect_fail "documents: unknown kind" "check" "$DL VALUES ('MM_PO','1','MM_GR','3','WHATEVER','1000',now(),'u')"
expect_fail "documents: links are append-only" "append-only\|immutable\|never" "UPDATE documents.document_link SET created_by='x'"
expect_fail "documents: links cannot be deleted" "append-only\|immutable\|never" "DELETE FROM documents.document_link"

export PGDATABASE=postgres; psql -qc "DROP DATABASE $DB"
echo; echo "passed=$pass failed=$fail"; [ $fail -eq 0 ]
