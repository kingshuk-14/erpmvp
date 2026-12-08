#!/usr/bin/env bash
# Edge verification against a RUNNING stack (WP-12 item 5). This is the check that has never been run: it needs the real back end under real Spring Security.
#   PUBLIC=https://erp.example.com ops/edge-check.sh                       # from outside: only the public port
#   PUBLIC=http://127.0.0.1:5173 MGMT=http://127.0.0.1:8081 ops/edge-check.sh   # on the host: also the management port
# Passes only if: actuator, Prometheus and API-docs paths are NOT served on the public URL (404, never 200 and never index.html); the API refuses a request
# without a token (401); /api/auth/mode and /healthz are public; no Access-Control-* header appears for a foreign Origin; and, when MGMT is given, health on the
# management port answers UP while /actuator/env, /actuator/beans and /actuator/heapdump are not exposed there (404) and an unauthenticated /actuator/prometheus
# answer is whatever you decided (printed, not judged).
set -u
PUBLIC="${PUBLIC:?set PUBLIC=<public base URL>}"; MGMT="${MGMT:-}"
fails=0
ok()  { echo "PASS  $1"; }
bad() { echo "FAIL  $1"; fails=$((fails+1)); }
code() { curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$@"; }
for p in /actuator /actuator/health /actuator/health/readiness /actuator/prometheus /actuator/env /v3/api-docs; do
  c="$(code "$PUBLIC$p")"; [ "$c" = 404 ] && ok "public $p is 404" || bad "public $p answered $c (expected 404)"
done
[ "$(code "$PUBLIC/healthz")" = 200 ] && ok "public /healthz is 200" || bad "public /healthz"
[ "$(code "$PUBLIC/api/auth/mode")" = 200 ] && ok "public /api/auth/mode is 200" || bad "public /api/auth/mode"
c="$(code "$PUBLIC/api/finance/accounts")"; { [ "$c" = 401 ] || [ "$c" = 403 ]; } && ok "API without a token is refused ($c)" || bad "API without a token answered $c"
curl -si --max-time 10 -H 'Origin: https://evil.example' "$PUBLIC/api/auth/mode" | grep -qi '^access-control-' && bad "Access-Control-* header for a foreign Origin" || ok "no CORS headers for a foreign Origin"
if [ -n "$MGMT" ]; then
  curl -s --max-time 10 "$MGMT/actuator/health/readiness" | grep -q '"UP"' && ok "management readiness is UP" || bad "management readiness is not UP"
  for p in /actuator/env /actuator/beans /actuator/heapdump /actuator/configprops /actuator/loggers; do
    c="$(code "$MGMT$p")"; [ "$c" = 404 ] && ok "management $p is not exposed (404)" || bad "management $p answered $c"
  done
  echo "INFO  management /actuator/prometheus answered $(code "$MGMT/actuator/prometheus") (decide: scrape-only network, or authenticated)"
fi
[ "$fails" = 0 ] && echo "edge check: all passed" || echo "edge check: $fails failed"
exit $((fails>0))
