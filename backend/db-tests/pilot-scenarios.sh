#!/usr/bin/env bash
# THE regression command (WP-17): runs the six pilot scenarios end to end on a REAL PostgreSQL 16 through the psql stand-in and writes a machine-readable
# result plus a human summary. Scenarios: procure-to-pay with TDS payable, order-to-cash with TDS receivable, project-to-margin (hours x grade rate),
# hire-to-onboard, timesheet-to-invoice with unbilled revenue, period close. The TDS, grade-cost and labour flags are switched on inside the test only.
#   OUT=/tmp/avb DB_SUFFIX= REGRESSION_OUT=$OUT/regression backend/db-tests/pilot-scenarios.sh
# Needs: JDK 21, psql and a reachable PostgreSQL (PG* environment, a role that may create databases), python3.
# Compiles the stand-in build first when $OUT is missing or older than the sources (SKIP_BUILD=1 refuses to build and fails instead).
# Output: $REGRESSION_OUT/pilot-scenarios.json, pilot-scenarios.txt, pilot-scenarios.evidence.md (prefilled evidence block, see docs/EVIDENCE_TEMPLATE.md).
# Exit code 0 only when every scenario passed.
# WHAT THIS IS NOT: it is not run under Maven, Spring or the pgjdbc driver (the stores run through a psql session bridge). Say so in any evidence.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$HERE/../.."
OUT="${OUT:-/tmp/avb}"; REG="${REGRESSION_OUT:-$OUT/regression}"; export OUT
mkdir -p "$REG"; rm -f "$REG"/pilot-scenarios.*
stale() { [ ! -d "$OUT/main" ] || [ -n "$(find "$ROOT/backend/src" "$ROOT/backend/standin/src" "$ROOT/backend/standin/stubs" -name "*.java" -newer "$OUT/main" -print -quit 2>/dev/null)" ]; }
if stale; then
  if [ -n "${SKIP_BUILD:-}" ]; then echo "pilot-scenarios: the stand-in build in $OUT is missing or older than the sources and SKIP_BUILD is set"; exit 2; fi
  echo "pilot-scenarios: building the stand-in harness into $OUT"
  bash "$ROOT/backend/standin/build.sh" > "$REG/build.log" 2>&1 || { tail -5 "$REG/build.log"; echo "pilot-scenarios: the build failed (see $REG/build.log)"; exit 2; }
  grep "^TOTAL" "$REG/build.log" | tail -1
fi
START=$(date +%s)
PG_CLASSES=PostgresPilotScenariosTest AV_SCENARIO_OUT="$REG" bash "$HERE/pg-stores.sh" > "$REG/run.log" 2>&1; RC=$?
if [ ! -f "$REG/pilot-scenarios.raw.json" ]; then tail -15 "$REG/run.log"; echo "pilot-scenarios: no result was written (see $REG/run.log)"; exit 2; fi
export REG RC START ROOT
python3 -I - <<'PY'
import json, os, subprocess, datetime, platform
reg, root = os.environ['REG'], os.environ['ROOT']
raw = json.load(open(os.path.join(reg, 'pilot-scenarios.raw.json')))
def sh(*a):
    try: return subprocess.check_output(a, cwd=root, stderr=subprocess.DEVNULL, text=True).strip()
    except Exception: return 'unknown'
commit = sh('git', 'rev-parse', 'HEAD'); dirty = bool(sh('git', 'status', '--porcelain'))
sc = raw['scenarios']
passed = sum(1 for s in sc if s['status'] == 'PASS')
doc = {
  'suite': 'pilot-scenarios', 'generatedAt': datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'),
  'commit': commit, 'workingTreeDirty': dirty, 'command': 'backend/db-tests/pilot-scenarios.sh',
  'environment': {'java': ([l for l in subprocess.run(['java', '-version'], capture_output=True, text=True).stderr.splitlines() if not l.startswith('Picked up')] or ['unknown'])[0], 'postgres': subprocess.run(['psql', '-Atqc', 'select version()'], capture_output=True, text=True, env={**os.environ, 'PGDATABASE': 'postgres'}).stdout.strip() or 'unknown',
                  'os': platform.platform(), 'harness': 'psql session bridge stand-in (not the pgjdbc driver), real Jdbc stores, real PostgreSQL 16'},
  'notRunUnder': ['Maven', 'Spring Boot', 'the pgjdbc driver', 'Flyway on boot'],
  'summary': {'scenarios': len(sc), 'passed': passed, 'failed': len(sc) - passed, 'steps': sum(len(s['steps']) for s in sc), 'seconds': int(__import__('time').time()) - int(os.environ['START'])},
  'status': 'PASS' if passed == len(sc) and os.environ['RC'] == '0' else 'FAIL', 'scenarios': sc,
}
json.dump(doc, open(os.path.join(reg, 'pilot-scenarios.json'), 'w'), indent=2)
txt = open(os.path.join(reg, 'pilot-scenarios.raw.txt')).read()
head = (f"Pilot scenarios: {doc['status']}  ({passed}/{len(sc)} scenarios, {doc['summary']['steps']} steps)\n"
        f"commit {commit[:12]}{' (working tree has uncommitted changes)' if dirty else ''}\n"
        "Stand-in run: real PostgreSQL 16 through the psql bridge; NOT run under Maven, Spring or the pgjdbc driver.\n\n")
open(os.path.join(reg, 'pilot-scenarios.txt'), 'w').write(head + txt)
ev = f"""### Evidence: pilot scenarios

- **Commit:** `{commit}`{' (working tree dirty)' if dirty else ''}
- **Command:** `backend/db-tests/pilot-scenarios.sh`
- **Environment:** {doc['environment']['postgres']}; stand-in harness (psql session bridge, real Jdbc stores); {doc['environment']['os']}
- **Output excerpt:**

```
{(head + txt).rstrip()}
```

- **Known gaps:** not run under Maven, Spring Boot, the pgjdbc driver or Flyway on boot; the Spring wiring, Jackson serialisation and Spring Security are not exercised; tests inside the scenarios use demo data only.
"""
open(os.path.join(reg, 'pilot-scenarios.evidence.md'), 'w').write(ev)
for f in ('pilot-scenarios.raw.json', 'pilot-scenarios.raw.txt'): os.remove(os.path.join(reg, f))
print(head + txt, end='')
raise SystemExit(0 if doc['status'] == 'PASS' else 1)
PY
