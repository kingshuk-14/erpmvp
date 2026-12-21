#!/usr/bin/env bash
# Stand-in OpenAPI export + client generation (springdoc cannot run here). Needs standin/build.sh to have run (OUT).
#   OUT=/tmp/avb backend/standin/gen-openapi.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; OUT="${OUT:-/tmp/avb}"
java -cp "$OUT/main:$OUT/test" harness.OpenApiDump "$OUT/main" "$HERE/../../docs/openapi/openapi.json" 2>&1 | grep -v '^Picked'
( cd "$HERE/../../frontend" && node scripts/gen-api-client.mjs )
