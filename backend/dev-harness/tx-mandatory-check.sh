#!/usr/bin/env bash
# Needs dev-harness/build.sh already run (OUT). Prints entries that can reach PostingApi.post/reverse (MANDATORY transaction), and RecordStore.findForUpdate (SELECT ... FOR UPDATE, meaningless outside a transaction), without a transaction opener.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; OUT="${OUT:-/tmp/avb}"; W="$(mktemp -d)"
javac -proc:none -cp "$OUT/main" -d "$W" "$HERE/tx/TxDump.java" 2>&1 | grep -v '^Picked' || true
java -cp "$OUT/main:$W" TxDump "$OUT/main" "$W/meta.tsv" 2>&1 | grep -v '^Picked' || true
( cd "$OUT/main" && javap -c -p -v -cp . $(find com -name '*.class' | sed 's/\.class$//; s|/|.|g' | grep -v '\.testsupport\.') ) > "$W/javapv.txt" 2>/dev/null
for kind in posting rowlock; do python3 -I "$HERE/tx/tx-callgraph.py" "$W" $kind; done
rm -rf "$W"
