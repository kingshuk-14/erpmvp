#!/usr/bin/env bash
# Maven Central is unreachable here, so `mvn` cannot resolve dependencies. This script compiles the REAL main sources
# against tiny hand-written stand-ins for Spring / Flyway / JUnit (dev-harness/stubs) and runs the unit tests with a
# mini JUnit runner. It proves: the code compiles, the plain-Java logic works, the bean graph wires, the permission
# lint and module-boundary rules hold. It does NOT prove: Spring behaviour, Jackson, the Jdbc* repositories, Flyway.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; BE="$HERE/.."; OUT="${OUT:-/tmp/avb}"
rm -rf "$OUT/main" "$OUT/test"; mkdir -p "$OUT/main" "$OUT/test"
JOPT=(-Xlint:-options -proc:none -parameters)   # -parameters: spring-boot-starter-parent compiles with it, and @PathVariable/@RequestParam without a name rely on it
# main + stubs
javac "${JOPT[@]}" -d "$OUT/main" $(find "$HERE/stubs" "$BE/src/main/java" -name '*.java')
# tests: everything except the Testcontainers/Spring-context test, plus the harness
javac "${JOPT[@]}" -cp "$OUT/main" -d "$OUT/test" \
  $(find "$BE/src/test/java" -name '*.java' ! -name 'LedgerPostgresTest.java') $(find "$HERE/src" -name '*.java')
echo "compiled: main=$(find "$OUT/main/com" -name '*.class' | wc -l) classes, tests+harness=$(find "$OUT/test" -name '*.class' | wc -l) classes"
cd "$BE"   # tests read src/main (boundary test) relative to the backend directory
java -cp "$OUT/main:$OUT/test" harness.MiniJunit "$OUT/test" "${1:-}"
