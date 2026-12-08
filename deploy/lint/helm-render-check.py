#!/usr/bin/env python3 -I
"""Renders deploy/helm/alphavyne with deploy/lint/helmr (a minimal Go text/template renderer; NOT Helm) under several value sets and checks the output.

What it can catch: template syntax errors, undefined functions or values, `required`/`fail` guards, invalid YAML, duplicate resource names, selectors that do
not match pod labels, Service ports that name no container port, probes on unknown ports, volumeMounts without a volume, HPA/Ingress/PDB targets that do not
exist, duplicate environment variables, and environment variable names that application.yml does not know.
What it cannot: Kubernetes schema validation (use `kubeconform`), Helm's own function semantics, hooks ordering, admission policies.
Usage: python3 -I deploy/lint/helm-render-check.py   (needs go and PyYAML)
"""
import copy, json, os, re, subprocess, sys, tempfile
import yaml

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
CHART = os.path.join(ROOT, "deploy", "helm", "alphavyne")
HELMR_SRC = os.path.join(ROOT, "deploy", "lint", "helmr")

def build():
    out = os.path.join(tempfile.gettempdir(), "helmr-" + str(os.getuid()))
    subprocess.run(["go", "build", "-o", out, "."], cwd=HELMR_SRC, check=True)
    return out

def merge(a, b):
    for k, v in b.items():
        if isinstance(v, dict) and isinstance(a.get(k), dict): merge(a[k], v)
        else: a[k] = v
    return a

BASE_OVERRIDES = {"auth": {"oidc": {"issuer": "https://idp.example/realms/avb", "jwksUri": "https://idp.example/certs"}}, "storage": {"s3": {"bucket": "avb-docs"}}}
SCENARIOS = {
    "defaults+required": BASE_OVERRIDES,
    "s3-static-keys": merge(copy.deepcopy(BASE_OVERRIDES), {"storage": {"s3": {"existingSecret": "avb-s3", "endpoint": "http://minio:9000", "pathStyle": True}}}),
    "gcs-token": {"auth": BASE_OVERRIDES["auth"], "storage": {"backend": "gcs", "gcs": {"bucket": "b", "tokenSecret": "gcs-tok"}}},
    "local-storage-rwx": {"auth": BASE_OVERRIDES["auth"], "storage": {"backend": "local"}},
    "local-auth-single": {"auth": {"mode": "local"}, "storage": {"s3": {"bucket": "b"}}, "backend": {"replicas": 1}, "autoscaling": {"enabled": False}, "ingress": {"internetFacing": False}},
    "oidc-no-hpa-tls-off": merge(copy.deepcopy(BASE_OVERRIDES), {"autoscaling": {"enabled": False}, "ingress": {"tls": {"enabled": False}}}),
    "ai-egress+secrets-mount": merge(copy.deepcopy(BASE_OVERRIDES), {"networkPolicy": {"ai": {"egress": True, "cidrs": ["203.0.113.0/24"]}}, "secretsBackend": {"awsRegion": "eu-west-1", "vaultAddress": "https://vault:8200", "fileMount": {"enabled": True, "secretName": "ext"}}, "imagePullSecrets": [{"name": "reg"}], "backend": {"extraEnv": [{"name": "X", "value": "y"}], "metrics": {"serviceMonitor": True}}}),
    "ingress-off": merge(copy.deepcopy(BASE_OVERRIDES), {"ingress": {"enabled": False}, "networkPolicy": {"enabled": False}, "podDisruptionBudget": {"enabled": False}}),
}
EXPECT_FAIL = {
    "oidc-without-issuer": ({"storage": {"s3": {"bucket": "b"}}}, "auth.oidc.issuer is required"),
    "s3-without-bucket": ({"auth": BASE_OVERRIDES["auth"]}, "storage.s3.bucket is required"),
    "local-auth-many-replicas": ({"auth": {"mode": "local"}, "storage": {"s3": {"bucket": "b"}}, "backend": {"replicas": 3}, "autoscaling": {"enabled": False}, "ingress": {"internetFacing": False}}, "only allowed for ONE replica"),
    "local-auth-with-hpa": ({"auth": {"mode": "local"}, "storage": {"s3": {"bucket": "b"}}, "backend": {"replicas": 1}, "ingress": {"internetFacing": False}}, "only allowed for ONE replica"),
    "local-auth-internet-facing": ({"auth": {"mode": "local"}, "storage": {"s3": {"bucket": "b"}}, "backend": {"replicas": 1}, "autoscaling": {"enabled": False}}, "not allowed when ingress.internetFacing=true"),
    "migrations-in-the-app-process": (merge(copy.deepcopy(BASE_OVERRIDES), {"migrations": {"mode": "onStart"}, "autoscaling": {"enabled": False}}), "migrations.mode must be 'job'"),
    "no-migration-db-user": (merge(copy.deepcopy(BASE_OVERRIDES), {"database": {"migrationUser": ""}}), "database.migrationUser is required"),
    "local-storage-rwo-many-replicas": ({"auth": BASE_OVERRIDES["auth"], "storage": {"backend": "local", "local": {"persistence": {"accessMode": "ReadWriteOnce"}}}}, "ReadWriteMany"),
}

def render(helmr, overrides):
    base = yaml.safe_load(open(os.path.join(CHART, "values.yaml")))
    vals = merge(base, copy.deepcopy(overrides))
    chart = yaml.safe_load(open(os.path.join(CHART, "Chart.yaml")))
    with tempfile.TemporaryDirectory() as d:
        json.dump(vals, open(d + "/v.json", "w")); json.dump(chart, open(d + "/c.json", "w"))
        return subprocess.run([helmr, CHART, d + "/v.json", d + "/c.json"], capture_output=True, text=True)

def labels_match(sel, labels): return all(labels.get(k) == v for k, v in sel.items())

def check(docs, name, known_env):
    errs = []
    byk = {}
    for d in docs:
        if not isinstance(d, dict) or "kind" not in d: errs.append("document without kind: %r" % (d,)); continue
        for f in ("apiVersion", "kind"):
            if f not in d: errs.append("%s missing %s" % (d.get("kind"), f))
        md = d.get("metadata") or {}
        if "name" not in md: errs.append("%s without metadata.name" % d["kind"]); continue
        k = (d["kind"], md["name"])
        if k in byk: errs.append("duplicate resource %s/%s" % k)
        byk[k] = d
    pods = []
    envs = {}
    for (kind, n), d in byk.items():
        if kind in ("Deployment", "Job"):
            for c in d["spec"]["template"]["spec"]["containers"]:
                if c["name"] in ("backend", "migrate"): envs[c["name"]] = {e["name"]: e for e in c.get("env", [])}
    if "backend" in envs and "migrate" in envs:
        b, m = envs["backend"], envs["migrate"]
        if b["MIGRATIONS_MODE"]["value"] != "skip" or m["MIGRATIONS_MODE"]["value"] != "only": errs.append("migration modes must be skip (backend) and only (migrate Job)")
        if b["DB_USER"]["value"] == m["DB_USER"]["value"]: errs.append("backend and migrate Job use the SAME database user")
        if b["DB_PASSWORD"]["valueFrom"]["secretKeyRef"]["name"] == m["DB_PASSWORD"]["valueFrom"]["secretKeyRef"]["name"]: errs.append("backend and migrate Job read the same database password Secret")
        if "APP_REPLICAS" not in b or "INTERNET_FACING" not in b: errs.append("backend lacks APP_REPLICAS / INTERNET_FACING")
    for (kind, n), d in byk.items():
        if kind in ("Deployment", "Job"):
            spec = d["spec"]; tpl = spec["template"]; pl = tpl["metadata"]["labels"]; ps = tpl["spec"]
            pods.append((n, pl))
            if kind == "Job" and ps.get("serviceAccountName") not in (None, "default"): errs.append("hook Job %s names ServiceAccount %s, which a pre-install hook cannot rely on" % (n, ps["serviceAccountName"]))
            if kind == "Deployment":
                if not labels_match(spec["selector"]["matchLabels"], pl): errs.append("%s selector does not match its pod labels" % n)
            vols = {v["name"]: v for v in ps.get("volumes", [])}
            for c in ps["containers"]:
                ports = {p["name"] for p in c.get("ports", []) if "name" in p}
                envn = [e["name"] for e in c.get("env", [])]
                dup = {e for e in envn if envn.count(e) > 1}
                if dup and kind == "Deployment": errs.append("%s/%s duplicate env %s" % (n, c["name"], sorted(dup)))
                for e in (envn if c["name"] in ("backend", "migrate") else []):
                    if e in known_env: continue
                    if e in ("AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "GCS_TOKEN", "JAVA_TOOL_OPTIONS", "SPRING_PROFILES_ACTIVE", "X"): continue
                    errs.append("%s/%s env %s is not an ${ENV} placeholder of application.yml" % (n, c["name"], e))
                for pr in ("startupProbe", "livenessProbe", "readinessProbe"):
                    p = c.get(pr)
                    if p and isinstance(p["httpGet"]["port"], str) and p["httpGet"]["port"] not in ports: errs.append("%s %s uses unknown port name %s" % (n, pr, p["httpGet"]["port"]))
                for vm in c.get("volumeMounts", []):
                    if vm["name"] not in vols: errs.append("%s mounts undefined volume %s" % (n, vm["name"]))
                for v in vols.values():
                    pvc = v.get("persistentVolumeClaim")
                    if pvc and ("PersistentVolumeClaim", pvc["claimName"]) not in byk: errs.append("%s uses missing PVC %s" % (n, pvc["claimName"]))
                if kind == "Deployment" and "resources" not in c: errs.append("%s/%s has no resources" % (n, c["name"]))
    for (kind, n), d in byk.items():
        if kind == "Service":
            sel = d["spec"]["selector"]
            tgt = [(pn, pl) for pn, pl in pods if labels_match(sel, pl)]
            if not tgt: errs.append("Service %s selects no pod template" % n)
            for p in d["spec"]["ports"]:
                if isinstance(p.get("targetPort"), str) and tgt:
                    # named port must exist on the selected workload
                    wl = [x for x in byk.values() if x["kind"] == "Deployment" and x["spec"]["template"]["metadata"]["labels"] == tgt[0][1]]
                    names = {pp.get("name") for c in wl[0]["spec"]["template"]["spec"]["containers"] for pp in c.get("ports", [])} if wl else set()
                    if p["targetPort"] not in names: errs.append("Service %s targetPort %s not a named container port" % (n, p["targetPort"]))
        if kind == "HorizontalPodAutoscaler" and (d["spec"]["scaleTargetRef"]["kind"], d["spec"]["scaleTargetRef"]["name"]) not in byk: errs.append("HPA %s targets a missing workload" % n)
        if kind == "PodDisruptionBudget" and not any(labels_match(d["spec"]["selector"]["matchLabels"], pl) for _, pl in pods): errs.append("PDB %s matches no pods" % n)
        if kind == "NetworkPolicy" and not any(labels_match(d["spec"]["podSelector"].get("matchLabels", {}), pl) for _, pl in pods): errs.append("NetworkPolicy %s matches no pods" % n)
        if kind == "Ingress":
            for r in d["spec"]["rules"]:
                for p in r["http"]["paths"]:
                    s = p["backend"]["service"]
                    if ("Service", s["name"]) not in byk: errs.append("Ingress backend service %s missing" % s["name"])
        if kind == "Deployment" and d["spec"].get("replicas") is not None and any(k[0] == "HorizontalPodAutoscaler" and byk[k]["spec"]["scaleTargetRef"]["name"] == n for k in byk):
            errs.append("Deployment %s sets replicas while an HPA owns it" % n)
    return errs

def main():
    env_names = set(re.findall(r"\$\{([A-Z0-9_]+)", open(os.path.join(ROOT, "backend/src/main/resources/application.yml")).read()))
    helmr = build(); bad = 0
    for name, ov in SCENARIOS.items():
        r = render(helmr, ov)
        if r.returncode != 0: print("FAIL %-28s render: %s" % (name, r.stderr.strip()[:400])); bad += 1; continue
        try: docs = [d for d in yaml.safe_load_all(r.stdout) if d]
        except yaml.YAMLError as e: print("FAIL %-28s output is not valid YAML: %s" % (name, str(e)[:300])); bad += 1; continue
        errs = check(docs, name, env_names)
        print("%s %-28s %d resources%s" % ("FAIL" if errs else "PASS", name, len(docs), "" if not errs else "\n     " + "\n     ".join(errs))); bad += bool(errs)
    for name, (ov, needle) in EXPECT_FAIL.items():
        r = render(helmr, ov)
        ok = r.returncode != 0 and needle in r.stderr
        print("%s %-28s guard refuses the install (%s)" % ("PASS" if ok else "FAIL", name, needle)); bad += not ok
    sys.exit(1 if bad else 0)

main()
