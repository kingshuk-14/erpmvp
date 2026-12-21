#!/usr/bin/env bash
# Loads the DEMO data set into a fresh in-memory stand-in harness (real controllers and services), twice, and checks the result.
#   OUT=/tmp/avb PORT=18080 ops/demo/test-demo.sh      (needs backend/standin/build.sh already run; no Postgres involved)
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$HERE/../.."; OUT="${OUT:-/tmp/avb}"; PORT="${PORT:-18080}"
LOG="$OUT/harness-demo.log"; mkdir -p "$OUT"
(cd "$ROOT/backend" && exec java -cp "$OUT/main:$OUT/test" harness.HarnessMain "$OUT/main" "$ROOT/frontend/dist" "$PORT" > "$LOG" 2>&1) &
HP=$!
trap 'kill $HP 2>/dev/null; wait $HP 2>/dev/null' EXIT
for i in $(seq 1 60); do grep -q "HARNESS READY" "$LOG" 2>/dev/null && break; sleep 1; done
export AV_ADMIN_PASSWORD="Harness-Bootstrap-Pw-1" AV_DEMO_APPROVER_PASSWORD="Demo-Approver-Pw-2026!x"
BASE="http://127.0.0.1:$PORT"
fail=0
check() { if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1 (expected $3, got $2)"; fail=1; fi; }
node "$HERE/demo-data.mjs" load --base "$BASE" > "$OUT/demo-load1.txt" 2>&1; check "first load exits cleanly" "$?" "0"
grep -q "Demo data loaded." "$OUT/demo-load1.txt" || { echo "FAIL  first load output"; tail -5 "$OUT/demo-load1.txt"; fail=1; }
node "$HERE/demo-data.mjs" load --base "$BASE" > "$OUT/demo-load2.txt" 2>&1; check "second load exits cleanly (repeatable)" "$?" "0"
check "second load skips the documents" "$(grep -c 'marker purchase order exists' "$OUT/demo-load2.txt")" "1"
check "second load imports no new rows" "$(grep -c 'row(s) committed' "$OUT/demo-load2.txt")" "0"
node "$HERE/demo-data.mjs" status --base "$BASE" > "$OUT/demo-status.json" 2>&1
j() { node -e "const s=JSON.parse(require('fs').readFileSync('$OUT/demo-status.json','utf8'));console.log(s['$1'])"; }
check "demo company is live in Finance" "$(j companyLoaded)" "true"
check "demo ledger balances (debits = credits)" "$(j ledgerBalanced)" "true"
check "4 demo partners (+ harness demo partners)" "$([ "$(j partners)" -ge 4 ] && echo ok)" "ok"
check "6 employees" "$(j employees)" "6"
check "2 purchase orders, 1 goods receipt, 1 vendor invoice" "$(j purchaseOrders)/$(j goodsReceipts)/$(j vendorInvoices)" "2/1/1"
check "2 opportunities (one won)" "$(j opportunities)" "2"
check "1 project, 1 timesheet, 1 leave request" "$(j projects)/$(j timesheets)/$(j leaveRequests)" "1/1/1"
[ $fail -eq 0 ] && echo "DEMO TEST PASSED" || echo "DEMO TEST FAILED"
exit $fail
