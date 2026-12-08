#!/usr/bin/env bash
# WP-12 item 5: runs the REAL frontend/nginx.conf (rendered the way the image does: envsubst of BACKEND_URL and IDP_ORIGIN only) in front of a stub back end and
# asserts the edge behaviour: actuator / Prometheus / API-docs paths are not reachable on the public port, CSP carries the IdP origin and nothing weaker,
# sign-in rate limit answers 429, request-body limits answer 413, no CORS header ever appears, the career-site proxy overwrites X-Forwarded-For.
# Needs: nginx, python3, curl. Ports: NGX_PORT (default 18423), STUB_PORT (default 18424). Touches only $TMP. NOT a test of Spring Security:
# whether the management port is reachable only on 8081 under the real back end is checked by ops/edge-check.sh against a running stack.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$HERE/../.."
NGX_PORT="${NGX_PORT:-18423}"; STUB_PORT="${STUB_PORT:-18424}"; TMP="$(mktemp -d /tmp/av-edge.XXXXXX)"; chmod 755 "$TMP"
fails=0; passes=0
ok()  { passes=$((passes+1)); echo "PASS  $1"; }
bad() { fails=$((fails+1)); echo "FAIL  $1"; }
cleanup() { [ -f "$TMP/nginx.pid" ] && kill "$(cat "$TMP/nginx.pid")" 2>/dev/null; [ -f "$TMP/stub.pid" ] && kill "$(cat "$TMP/stub.pid")" 2>/dev/null; rm -rf "$TMP"; }
trap cleanup EXIT

mkdir -p "$TMP/html" "$TMP/tmp"; echo '<html>spa</html>' > "$TMP/html/index.html"
cat > "$TMP/stub.py" <<'PY'
import json, sys
from http.server import BaseHTTPRequestHandler, HTTPServer
class H(BaseHTTPRequestHandler):
    def _go(self):
        n = int(self.headers.get('Content-Length') or 0)
        body = self.rfile.read(n) if n else b''
        out = json.dumps({"path": self.path, "method": self.command, "bytes": len(body), "xff": self.headers.get('X-Forwarded-For'), "host": self.headers.get('Host')}).encode()
        self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(out))); self.end_headers(); self.wfile.write(out)
    do_GET = do_POST = do_PUT = do_DELETE = do_OPTIONS = _go
    def log_message(self, *a): pass
HTTPServer(('127.0.0.1', int(sys.argv[1])), H).serve_forever()
PY
python3 -I "$TMP/stub.py" "$STUB_PORT" & echo $! > "$TMP/stub.pid"

render() {   # $1 = IDP_ORIGIN
  # the image's entrypoint runs envsubst on the template; envsubst (gettext) may be missing here, so the same two substitutions are done in Python
  python3 -I -c 'import sys; t=open(sys.argv[1]).read().replace("${BACKEND_URL}", sys.argv[2]).replace("${IDP_ORIGIN}", sys.argv[3]); sys.stdout.write(t)' "$ROOT/frontend/nginx.conf" "http://127.0.0.1:$STUB_PORT" "$1" \
    | sed -e "s/listen 8080;/listen 127.0.0.1:$NGX_PORT;/" -e "s#root /usr/share/nginx/html;#root $TMP/html;#" > "$TMP/default.conf"
  cat > "$TMP/nginx.conf" <<CONF
worker_processes 1; pid $TMP/nginx.pid; error_log $TMP/error.log warn;
events { worker_connections 64; }
http { include /etc/nginx/mime.types; access_log off; client_body_temp_path $TMP/tmp/body; proxy_temp_path $TMP/tmp/proxy; fastcgi_temp_path $TMP/tmp/f; uwsgi_temp_path $TMP/tmp/u; scgi_temp_path $TMP/tmp/s;
  include $TMP/default.conf; }
CONF
}
start() { nginx -c "$TMP/nginx.conf" || { echo "nginx did not start"; cat "$TMP/error.log"; exit 2; }; sleep 0.5; }
stop()  { [ -f "$TMP/nginx.pid" ] && kill "$(cat "$TMP/nginx.pid")" 2>/dev/null; sleep 0.5; rm -f "$TMP/nginx.pid"; }
code() { curl -s -o /dev/null -w '%{http_code}' "$@"; }
B="http://127.0.0.1:$NGX_PORT"

render "https://idp.example.test"
nginx -t -c "$TMP/nginx.conf" >/dev/null 2>"$TMP/t.log" && ok "nginx -t accepts the rendered config" || { bad "nginx -t: $(cat "$TMP/t.log")"; exit 1; }
start
sleep 0.3
[ "$(code "$B/healthz")" = 200 ] && ok "/healthz answers 200" || bad "/healthz"
[ "$(code "$B/")" = 200 ] && ok "SPA index served" || bad "SPA index"
for p in /actuator /actuator/health /actuator/health/readiness /actuator/prometheus /actuator/info /management/x /v3/api-docs /swagger-ui/index.html; do
  [ "$(code "$B$p")" = 404 ] && ok "public port: $p is 404" || bad "public port: $p is not 404 ($(code "$B$p"))"
done
curl -s "$B/api/orders" | grep -q '"path": *"/api/orders"' && ok "/api is proxied to the back end" || bad "/api not proxied"
H="$(curl -sI "$B/")"
echo "$H" | grep -qi "^content-security-policy:.*connect-src 'self' https://idp.example.test;" && ok "CSP connect-src carries the IdP origin" || bad "CSP connect-src: $(echo "$H" | grep -i content-security)"
echo "$H" | grep -qi "form-action 'self' https://idp.example.test;" && ok "CSP form-action carries the IdP origin" || bad "CSP form-action"
echo "$H" | grep -i "^content-security-policy" | grep -q "default-src 'self'" && ok "CSP default-src stays 'self'" || bad "CSP default-src"
if echo "$H" | grep -i "^content-security-policy" | grep -Eq "unsafe-eval|script-src[^;]*unsafe-inline|\*|https:( |;)"; then bad "CSP is weakened (unsafe-eval / script unsafe-inline / wildcard)"; else ok "CSP has no unsafe-eval, no script unsafe-inline, no wildcard"; fi
for h in "x-content-type-options: nosniff" "x-frame-options: deny" "referrer-policy: no-referrer"; do echo "$H" | grep -qi "^$h" && ok "header $h" || bad "header $h"; done
# CORS: none added by the edge, none requested
R="$(curl -si -H 'Origin: https://evil.example' "$B/api/orders")"
echo "$R" | grep -qi "access-control-" && bad "an Access-Control-* header appeared" || ok "no Access-Control-* header for a foreign Origin"
R="$(curl -si -X OPTIONS -H 'Origin: https://evil.example' -H 'Access-Control-Request-Method: POST' "$B/api/orders")"
echo "$R" | grep -qi "access-control-" && bad "preflight answered with CORS headers" || ok "no CORS headers on a preflight"
# request-body limits
head -c 20000 /dev/zero | tr '\0' 'a' > "$TMP/20k"; head -c 3000000 /dev/zero | tr '\0' 'a' > "$TMP/3m"; head -c 300000 /dev/zero | tr '\0' 'a' > "$TMP/300k"
[ "$(code -X POST --data-binary @"$TMP/20k" "$B/api/auth/mfa/verify")" = 413 ] && ok "sign-in endpoints: 20 KB body is 413" || bad "auth body limit"
[ "$(code -X POST --data-binary @"$TMP/3m" "$B/api/fi/journals")" = 413 ] && ok "/api default: 3 MB body is 413" || bad "api body limit"
[ "$(code -X POST --data-binary @"$TMP/300k" "$B/api/public/careers/x/apply")" = 413 ] && ok "career-site API: 300 KB body is 413" || bad "careers body limit"
c="$(code -X POST --data-binary @"$TMP/3m" "$B/api/migration/stage")"; [ "$c" = 200 ] && ok "/api/migration keeps the large-body ceiling (3 MB passes)" || bad "migration large body (got $c)"
# career site: X-Forwarded-For overwritten, not appended
XF="$(curl -s -H 'X-Forwarded-For: 6.6.6.6' "$B/api/public/careers/x" | python3 -I -c 'import sys,json; print(json.load(sys.stdin)["xff"])')"
[ "$XF" = "127.0.0.1" ] && ok "career-site proxy overwrites a client-supplied X-Forwarded-For" || bad "careers X-Forwarded-For was '$XF'"
# sign-in rate limit (10 r/min, burst 10): the 12th rapid request must be refused
last=0; for i in $(seq 1 14); do last="$(code -X POST -d '{}' "$B/api/auth/login")"; [ "$last" = 429 ] && break; done
[ "$last" = 429 ] && ok "sign-in rate limit answers 429 after the burst" || bad "no 429 after 14 rapid sign-in requests (last $last)"
stop

# empty IDP_ORIGIN (local logins): CSP must not gain anything
render ""
start
H="$(curl -sI "$B/")"
CSP="$(echo "$H" | grep -i '^content-security-policy' | tr -d '\r')"
echo "$CSP" | grep -qi "connect-src 'self' ;" && ok "empty IDP_ORIGIN: connect-src stays 'self' only" || bad "empty IDP_ORIGIN CSP: $CSP"
echo "$CSP" | grep -q "http" && bad "empty IDP_ORIGIN: an http(s) origin leaked into the CSP" || ok "empty IDP_ORIGIN: no origin in the CSP"
stop
echo "edge check: $passes passed, $fails failed"
[ "$fails" = 0 ]
