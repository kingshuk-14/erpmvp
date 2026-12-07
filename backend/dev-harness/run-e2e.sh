#!/usr/bin/env bash
# Runs the Playwright suites one at a time, each against a FRESH in-memory harness (state lives in memory), and prints a per-suite summary.
#   OUT=/tmp/avb PORT=18080 backend/dev-harness/run-e2e.sh [suite ...]        (default: every frontend/e2e/*.e2e.mjs)
# Needs: dev-harness/build.sh already run (OUT), `npm run build` already run (frontend/dist), Playwright (PLAYWRIGHT_MODULE, PLAYWRIGHT_BROWSERS_PATH).
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$HERE/../.."; OUT="${OUT:-/tmp/avb}"; PORT="${PORT:-18080}"
cd "$ROOT/frontend"
suites=("$@"); [ ${#suites[@]} -eq 0 ] && suites=($(ls e2e/*.e2e.mjs | sed 's|e2e/||; s|\.e2e\.mjs||'))
total_fail=0; summary=()
for s in "${suites[@]}"; do
  opts=(); [ "$s" = "mfa" ] && opts=(-Dharness.mfa=on)
  (cd "$ROOT/backend" && exec java "${opts[@]}" -cp "$OUT/main:$OUT/test" harness.HarnessMain "$OUT/main" "$ROOT/frontend/dist" "$PORT" > "$OUT/harness-$s.log" 2>&1) &
  HP=$!
  for i in $(seq 1 60); do grep -q "HARNESS READY" "$OUT/harness-$s.log" 2>/dev/null && break; sleep 1; done
  for attempt in 1 2; do
    res=$(BASE="http://127.0.0.1:$PORT" SHOTS="$OUT/shots" node "e2e/$s.e2e.mjs" 2>&1); code=$?
    [ $code -eq 0 ] && break
    [ $attempt -eq 1 ] && { echo "suite $s failed once; the harness is restarted for one retry" >&2; kill "$HP" 2>/dev/null; wait "$HP" 2>/dev/null; (cd "$ROOT/backend" && exec java "${opts[@]}" -cp "$OUT/main:$OUT/test" harness.HarnessMain "$OUT/main" "$ROOT/frontend/dist" "$PORT" > "$OUT/harness-$s.log" 2>&1) & HP=$!; for i in $(seq 1 60); do grep -q "HARNESS READY" "$OUT/harness-$s.log" 2>/dev/null && break; sleep 1; done; }
  done
  kill "$HP" 2>/dev/null; wait "$HP" 2>/dev/null
  p=$(echo "$res" | grep -c '^PASS'); f=$(echo "$res" | grep -c '^FAIL')
  [ $code -ne 0 ] && { f=$((f>0?f:1)); echo "$res" | grep -A1 '^FAIL' | head -6; }
  summary+=("$s pass=$p fail=$f"); total_fail=$((total_fail+f))
done
printf '%s\n' "${summary[@]}"
echo "E2E TOTAL failed=$total_fail"
[ $total_fail -eq 0 ]
