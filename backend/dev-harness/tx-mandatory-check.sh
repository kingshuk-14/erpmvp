#!/usr/bin/env bash
# Needs dev-harness/build.sh already run (OUT). Prints entries that can reach PostingApi.post/reverse (MANDATORY transaction), and RecordStore.findForUpdate (SELECT ... FOR UPDATE, meaningless outside a transaction), without a transaction opener.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; OUT="${OUT:-/tmp/avb}"; W="$(mktemp -d)"
# A stale or foreign $OUT gives a wrong answer (an old build of the default OUT once reported a rowlock entry that has been transactional since 2026-11-27): say which build is checked and refuse a build older than the sources.
echo "checking build $OUT/main (built $(date -r "$OUT/main" +%F\ %T 2>/dev/null || echo unknown))"
if [ -n "$(find "$HERE/../src/main/java" -name '*.java' -newer "$OUT/main" -print -quit 2>/dev/null)" ]; then echo "STALE: sources are newer than $OUT/main; run dev-harness/build.sh with the same OUT first" >&2; exit 3; fi
javac -proc:none -cp "$OUT/main" -d "$W" "$HERE/tx/TxDump.java" 2>&1 | grep -v '^Picked' || true
java -cp "$OUT/main:$W" TxDump "$OUT/main" "$W/meta.tsv" 2>&1 | grep -v '^Picked' || true
( cd "$OUT/main" && javap -c -p -v -cp . $(find com -name '*.class' | sed 's/\.class$//; s|/|.|g' | grep -v '\.testsupport\.') ) > "$W/javapv.txt" 2>/dev/null
for kind in posting rowlock; do python3 -I "$HERE/tx/tx-callgraph.py" "$W" $kind; done
rm -rf "$W"
