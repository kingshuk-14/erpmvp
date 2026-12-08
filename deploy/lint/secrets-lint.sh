#!/usr/bin/env bash
# WP-12: fail if a deployable file carries a hard-coded secret default.
# Checks Dockerfiles, compose files, Helm values and application.yml.
set -u
cd "$(dirname "$0")/../.."
fail=0
# docker-compose.yml is the development stack (dev profile): its defaults are allowed by lint:allow markers
FILES="backend/Dockerfile frontend/Dockerfile docker-compose.yml docker-compose.onprem.yml deploy/helm/alphavyne/values.yaml backend/src/main/resources/application.yml"
# key names that hold secrets
KEY='(password|passwd|secret|token|api[_-]?key|private[_-]?key|encryption[_-]?key)'
for f in $FILES; do
  [ -f "$f" ] || continue
  # (1) a ${VAR:-literal} / ${VAR:literal} default with a non-empty literal on a secret-named key
  # (2) a plain non-empty literal value on a secret-named key (not a ${...} expression, not a reference name)
  hits=$(python3 -I - "$f" "$KEY" <<'PY'
import re,sys
f,key=sys.argv[1],sys.argv[2]
k=re.compile(key,re.I)
ok_name=re.compile(r'(existingSecret|secretName|secretKey|passwordKey|imagePullSecrets|_ref\b|-ref\b|token-ttl|ttl|min[-_]?length|max[-_]|history|expir|enabled|required)',re.I)
for n,line in enumerate(open(f),1):
    t=line.split('#')[0].rstrip()
    m=re.match(r'\s*-?\s*([A-Za-z0-9_.-]+)\s*[:=]\s*(.*)$',t)
    if not m: continue
    name,val=m.group(1),m.group(2).strip().strip('"\'')
    if not k.search(name) or ok_name.search(name) or not val: continue
    if 'lint:allow' in line: continue
    d=re.search(r'\$\{[A-Za-z0-9_]+(:-|:(?!-))([^}?]+)\}',val)
    if d and d.group(2).strip(): print(f"{n}: {line.strip()}"); continue
    if not val.startswith('$') and not re.match(r'^(true|false|null|\[\]|\{\})$',val) and not re.match(r'^[a-z-]+$',val) :
        print(f"{n}: {line.strip()}")
PY
)
  if [ -n "$hits" ]; then echo "FAIL $f"; echo "$hits" | sed 's/^/   /'; fail=1; fi
done
# build contexts must not ship env files or git history
for d in backend frontend; do
  di="$d/.dockerignore"
  [ -f "$di" ] || { echo "FAIL no $di"; fail=1; continue; }
  for p in '.env' '.git'; do grep -q -F "$p" "$di" || { echo "FAIL $di lacks $p"; fail=1; }; done
done
[ $fail = 0 ] && echo "secrets-lint: PASS" || echo "secrets-lint: FAIL"
exit $fail
