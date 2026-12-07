#!/usr/bin/env bash
# Offline OpenAPI export + client generation (springdoc cannot run here). Needs dev-harness/build.sh to have run (OUT).
#   OUT=/tmp/avb backend/dev-harness/gen-openapi.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; OUT="${OUT:-/tmp/avb}"
java -cp "$OUT/main:$OUT/test" harness.OpenApiDump "$OUT/main" "$HERE/../../docs/openapi/openapi.json" 2>&1 | grep -v '^Picked'
( cd "$HERE/../../frontend" && node scripts/gen-api-client.mjs )
