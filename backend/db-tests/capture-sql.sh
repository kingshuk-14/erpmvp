#!/usr/bin/env bash
# Builds the harness and writes /tmp/avb/sql.tsv: every SQL statement the Jdbc* repositories issue (see SqlCapture).
set -euo pipefail
export OUT="${OUT:-/tmp/avb}"; bash "$(dirname "$0")/../dev-harness/build.sh" >/dev/null
java -cp "$OUT/main:$OUT/test" harness.SqlCapture "$OUT/main" | grep -v '^Picked' > "$OUT/sql.tsv"
echo "captured $(wc -l < "$OUT/sql.tsv") statements -> $OUT/sql.tsv"
