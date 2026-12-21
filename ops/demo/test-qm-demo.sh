#!/usr/bin/env bash
# Loads the QM DEMO data into a fresh in-memory stand-in harness twice and checks it is repeatable.
#   OUT=/tmp/avb PORT=18080 ops/demo/test-qm-demo.sh
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$HERE/../.."; OUT="${OUT:-/tmp/avb}"; PORT="${PORT:-18080}"
LOG="$OUT/harness-qmdemo.log"; mkdir -p "$OUT"
(cd "$ROOT/backend" && exec java -cp "$OUT/main:$OUT/test" harness.HarnessMain "$OUT/main" "$ROOT/frontend/dist" "$PORT" > "$LOG" 2>&1) &
HP=$!
trap 'kill $HP 2>/dev/null; wait $HP 2>/dev/null' EXIT
for i in $(seq 1 60); do grep -q "HARNESS READY" "$LOG" 2>/dev/null && break; sleep 1; done
export AV_ADMIN_PASSWORD="Harness-Bootstrap-Pw-1"
BASE="http://127.0.0.1:$PORT"; fail=0
check() { if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1 (expected $3, got $2)"; fail=1; fi; }
node "$HERE/qm-demo-data.mjs" load --base "$BASE" --plant 1010 > "$OUT/qmdemo1.txt" 2>&1; check "first load exits cleanly" "$?" "0"
grep -q "QM demo data loaded" "$OUT/qmdemo1.txt" || { echo "FAIL  first load output"; tail -5 "$OUT/qmdemo1.txt"; fail=1; }
node "$HERE/qm-demo-data.mjs" load --base "$BASE" --plant 1010 > "$OUT/qmdemo2.txt" 2>&1; check "second load exits cleanly" "$?" "0"
check "second load loads nothing" "$(grep -c 'nothing loaded' "$OUT/qmdemo2.txt")" "1"
[ $fail -eq 0 ] && echo "QM DEMO TEST PASSED" || echo "QM DEMO TEST FAILED"
exit $fail
