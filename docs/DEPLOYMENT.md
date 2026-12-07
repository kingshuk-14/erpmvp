# AlphaVyne deployment guide

Scope: running the same two images (back end, front end) on AWS, Google Cloud, Azure or on-premises. **Read the status box first.**

> **Status of this guide (2026-11-26).** Written from the code and configuration, not from a running system. Verified: the Java seams (object storage, secret references, cluster-safe jobs) by unit tests against local fakes and, for the lock, against real PostgreSQL sessions; `docker compose config` accepts both compose files. **Not verified:** `mvn verify`, the back end under real Spring and Spring Security, Flyway on boot, any container build or start, `helm lint/template` and `terraform validate` (neither CLI was available), any real cloud service, Keycloak with the supplied realm, the GitHub Actions workflow. Treat the first real deployment as the test of everything below. Section 11 lists what to check first.

## 1. Architecture at run time
- **backend** (Spring Boot, port 8080 API, port 8081 management: health and Prometheus) and **frontend** (nginx, port 8080: serves the SPA, proxies `/api` to the back end, security headers, rate limits). Stateless apart from the database and the object store.
- **PostgreSQL 16** with the `vector` extension. One schema per module; Flyway runs per schema (`app.DatabaseMigrations`).
- **Object store** for documents, attachments and the PLM vault: local disk, S3 API (AWS S3, MinIO, Ceph...), or Google Cloud Storage. Chosen by `STORAGE_BACKEND`.
- **Identity provider** (OIDC) for SSO, or local logins with mandatory MFA (A-09). MFA assertion by the IdP is required for OIDC users (A-61).
- **AI**: default-deny. Nothing leaves the network until an administrator enables a provider and the data classes it may receive (A-62). A NetworkPolicy in the chart is the second lock.

## 2. Configuration reference (environment variables)
Every setting has a default in `backend/src/main/resources/application.yml`. Secrets are never values in configuration: either a plain environment variable fed from a Secret, or a **secret reference** (`env:`, `file:`, `aws-sm:`, `gcp-sm:`, `azure-kv:`, `vault:`; see `platform.secrets.api.SecretRefs`).

| Area | Variables |
|---|---|
| Database | `DB_URL`, `DB_USER`, `DB_PASSWORD` |
| Auth | `AUTH_MODE` (local\|oidc), `JWT_SECRET` (>= 32 chars, identical on every replica), `MFA_ENCRYPTION_KEY`, `BOOTSTRAP_ADMIN_PASSWORD`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `OIDC_AUDIENCE`, `OIDC_USERNAME_CLAIM`, `OIDC_MFA_ACR_VALUES`, `OIDC_MFA_AMR_VALUES`, `OIDC_AUTO_PROVISION` |
| Object storage | `STORAGE_BACKEND` (local\|s3\|gcs); S3: `STORAGE_S3_BUCKET`, `_REGION`, `_ENDPOINT` (MinIO), `_PATH_STYLE`, `_ACCESS_KEY_REF`, `_SECRET_KEY_REF`, `_SESSION_TOKEN_REF` (empty refs = AWS credential chain: env keys, then EKS IRSA); GCS: `STORAGE_GCS_BUCKET`, `_ENDPOINT`, `_TOKEN_REF` (empty = metadata server / Workload Identity); local: `STORAGE_LOCAL_DIR` |
| Secret backends | `SECRETS_FILE_DIR`, `AWS_REGION`, `SECRETS_AWS_ENDPOINT`, `SECRETS_AWS_STS_ENDPOINT`, `VAULT_ADDR`, `VAULT_TOKEN`, `VAULT_NAMESPACE`, `VAULT_KV_MOUNT`, `GCP_ACCESS_TOKEN`, `AZURE_KEYVAULT_TOKEN` |
| Jobs | `JOBS_ENABLED`, `JOBS_NAMES` (`outbox-dispatch` default; opt in `src-risk-refresh,src-scorecards,mm-reorder`) |
| Migrations | `MIGRATIONS_MODE` = `on-start` (default) \| `skip` \| `only` |
| Operations | `MANAGEMENT_PORT` (8081), `SHUTDOWN_TIMEOUT` (30s), `SPRING_PROFILES_ACTIVE=json-logs`, `JAVA_TOOL_OPTIONS`, `CORS_ORIGINS`, `FORWARD_HEADERS_STRATEGY`, `HTTP_TIMEOUT_SECONDS` |
| Config transport | `CONFIG_TRANSPORT_KEY` (>= 32 chars; signed export/import of configuration), `CONFIG_FOUR_EYES` |

## 3. Multi-replica behaviour
- **Background jobs** run through a PostgreSQL advisory lock (`pg_try_advisory_xact_lock`): on N replicas each job runs on one at a time and the lock is released if its holder dies. Jobs: `outbox-dispatch` (on by default), `src-risk-refresh`, `src-scorecards`, `mm-reorder` (opt in; the reorder job only creates DRAFT requisitions under a service principal holding `mm.pr.create`). `db-tests/cluster-lock.sh` proves the lock semantics with concurrent real sessions.
- **Flyway at start-up.** Flyway takes a PostgreSQL advisory lock on each schema's history table, so replicas that start together queue and the late ones find nothing to apply. Two safer patterns are supported: `MIGRATIONS_MODE=only` in a one-shot Job (the Helm pre-install/pre-upgrade hook and the compose `migrate` service) with replicas on `MIGRATIONS_MODE=skip`; or `on-start` for small installs. Readiness is not reported until migration has finished. **Rolling upgrades need expand/contract migrations**: a migration must stay compatible with the previous version, because old and new pods run side by side. Do not rename or drop in the same release that stops using a column.
- **Sessions** are stateless bearer tokens. In local mode all replicas must share `JWT_SECRET` (HS256); prefer OIDC (asymmetric keys) for anything multi-replica or internet-facing (A-60).
- **Object store**: with `local`, the directory must be a shared volume (ReadWriteMany) when there is more than one replica; the chart refuses otherwise.

## 4. Health, shutdown, metrics, logs
- Management port 8081 (never published by the ingress or compose): `/actuator/health/liveness` (process only), `/actuator/health/readiness` (migrations done + database answers), `/actuator/prometheus`. The liveness group deliberately excludes the database so a database outage does not restart every pod.
- Graceful shutdown: `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase=30s`. Kubernetes: `preStop` sleep 10 s then SIGTERM; `terminationGracePeriodSeconds` 60 (must exceed both). The job scheduler stops on shutdown.
- Logs: set `SPRING_PROFILES_ACTIVE=json-logs` for one JSON object per line on stdout (logstash encoder). Default is plain text.
- Unverified: whether Spring Security applies to the management port as intended (the main filter chain permits all and decides per handler). Check that `/actuator/**` is reachable only on 8081 and that nothing sensitive is exposed (`include: health,info,prometheus`).

## 5. Kubernetes (any cloud or on-prem): Helm
Chart: `deploy/helm/alphavyne`. Prerequisites: a cluster with an ingress controller, a managed or in-cluster PostgreSQL 16 with `CREATE EXTENSION vector` allowed, an object store, an OIDC provider (or local mode), TLS certificates (cert-manager or your CA).
1. Create secrets (never in `values.yaml`): `alphavyne-db` (`DB_PASSWORD`), `alphavyne-app` (`JWT_SECRET`, `MFA_ENCRYPTION_KEY`, `BOOTSTRAP_ADMIN_PASSWORD`, `CONFIG_TRANSPORT_KEY`), optionally the S3/GCS credentials. Use External Secrets Operator, Sealed Secrets or your cloud's CSI driver.
2. Install: `helm upgrade --install alphavyne deploy/helm/alphavyne -n alphavyne --create-namespace -f my-values.yaml`. Keep the release name `alphavyne`: the chart's ServiceAccount is `<release>-alphavyne`, which is the name the Terraform IRSA / Workload Identity trust (`k8s_service_account`, default `alphavyne-alphavyne`) is bound to; another release name needs `serviceAccount.name` or that variable changed. The migration Job runs first (pre-install/pre-upgrade hook).
3. Values to set: `database.url`, `auth.oidc.*`, `storage.*`, `ingress.host`, `serviceAccount.annotations` (IRSA role or GCP service account), `networkPolicy.databaseCidrs`, image repositories/tags. AI egress: `networkPolicy.ai.egress=true` plus `networkPolicy.ai.cidrs` only if a provider is approved.
4. Autoscaling (CPU HPA, min 2, max 6), PodDisruptionBudget, topology spread and a non-root read-only-root-filesystem security context are on by default.
**Not validated:** no `helm lint` or `helm template` has been run (no Helm binary); the templates were only checked for balanced blocks. Run both and `kubeconform` first.

### AWS (EKS + RDS + S3)
`deploy/terraform/aws` (VPC, EKS with IRSA, RDS PostgreSQL 16 with managed master password, S3 with versioning and SSE, IAM role for the back end). Apply, then feed the outputs into the Helm values (`terraform output helm_values_hint`). The back end obtains S3 credentials from IRSA (STS web identity; tested only against a fake STS), so no access keys exist. `CREATE EXTENSION vector;` once as the master user. Sync the RDS-managed secret into `alphavyne-db` (External Secrets).
### Google Cloud (GKE + Cloud SQL + GCS)
`deploy/terraform/gcp` (VPC, GKE Autopilot, Cloud SQL 16 on private IP with PITR, GCS, Workload Identity binding). Annotate the service account with `iam.gke.io/gcp-service-account`; leave `storage.gcs.tokenSecret` empty so the token comes from the metadata server (tested only against a fake). The database password is generated by Terraform and lands in state: protect the state or create the user outside Terraform.
### Azure
No Terraform example and **no Azure Blob backend** (A-240). AKS + Azure Database for PostgreSQL Flexible Server (allow-list the `VECTOR` extension) work with the same chart; for objects use the S3 API (MinIO in the cluster or an S3-compatible gateway). Key Vault references (`azure-kv:`) and managed-identity tokens are implemented but only tested against a fake.

## 6. On-premises with Docker Compose
`docker-compose.onprem.yml`: PostgreSQL (pgvector), MinIO (+ bucket creation), one-shot `migrate`, back end, front end, optional Keycloak (`--profile sso`). Set `DB_PASSWORD`, `JWT_SECRET`, `MFA_ENCRYPTION_KEY`, `BOOTSTRAP_ADMIN_PASSWORD`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` (the file refuses to start without them). Air-gap: build on a connected machine, `docker save`/`load` the images (including pgvector, minio, mc, keycloak). Put a TLS-terminating reverse proxy in front (bind the front end to localhost, `BIND_ADDRESS`) and send `X-Forwarded-Proto`. Single host: no high availability; see section 8 for backup. Keycloak runs in `start-dev` mode here: for production use `start`, TLS, a hostname and an external database.
### OIDC with Keycloak (supplied realm `deploy/keycloak/alphavyne-realm.json`)
Public client `alphavyne-web` (authorization code + PKCE S256, no secret), redirect URI `${PUBLIC_URL}/` (the app uses hash routing and a redirect URI may not carry a fragment, so the IdP returns to the site root with `?code=&state=`), audience mapper `alphavyne-api`, TOTP forced as a default required action. Back end: `AUTH_MODE=oidc OIDC_ISSUER=<issuer> OIDC_AUDIENCE=alphavyne-api`. **MFA assertion caveat:** Keycloak does not emit `amr` by itself; the realm adds a fixed `amr: ["pwd","otp"]` claim, which is only true while the realm's browser flow requires OTP for every user (all users must have configured TOTP). Have this reviewed, or switch to a step-up/LoA flow and set `OIDC_MFA_ACR_VALUES` (A-242). In the front end add the IdP origin to the CSP `connect-src` and `form-action` in `frontend/nginx.conf`.

## 7. Object storage options
| Backend | Use | Notes |
|---|---|---|
| `s3` | AWS S3, MinIO, Ceph RGW, R2 | SigV4 implemented in the application; no multipart (objects are held in memory), no SSE-KMS headers; bucket-level encryption still applies |
| `gcs` | Google Cloud Storage | JSON API with bearer token; no resumable uploads |
| `local` | single host | atomic writes; shared RWX volume for several replicas |
Files are content-addressed by SHA-256 (`platform.documents.api.BlobStore`) and the hash is verified on every read. **The PLM vault still stores blobs inside PostgreSQL** (it has not been switched to `BlobStore` yet to avoid a conflict with another branch; see merge notes in STATUS.md).

## 8. Backup and restore
What to protect: (1) PostgreSQL, (2) the object store, (3) secrets and keys (`JWT_SECRET`, `MFA_ENCRYPTION_KEY`, `CONFIG_TRANSPORT_KEY`: losing `MFA_ENCRYPTION_KEY` locks users out of MFA), (4) configuration exports.
- **PostgreSQL**: managed services: automated backups plus PITR (RDS retention 14 days and Cloud SQL PITR are set in the Terraform examples). Self-managed: base backups plus WAL archiving (pgBackRest or Barman), plus a nightly logical `pg_dump -Fc` for portability. Take a manual snapshot before every upgrade.
- **Object store**: bucket versioning is on in the examples; add cross-region replication for DR. MinIO: `mc mirror` to a second site, or bucket replication. Local: file-level backup of the volume taken with the database backup (blobs are immutable and content-addressed, so a slightly newer blob set than the database is safe; a blob missing for a recorded hash is not).
- **Configuration**: schedule a signed transport-bundle export from the Admin Console (needs `CONFIG_TRANSPORT_KEY`) and store it with the backups.
- **Restore test (quarterly, mandatory):** restore the database to a scratch instance, start the back end against it with `MIGRATIONS_MODE=skip`, sign in, run the ledger integrity check in the Admin Console (hash chain), open a document that has an attachment. Record the elapsed time as your measured RTO.

## 9. Upgrade procedure
1. Read the release's DECISIONS/STATUS notes and the new migrations; confirm they are expand-only for a rolling upgrade (section 3).
2. Snapshot the database; confirm object-store versioning.
3. Kubernetes: `helm upgrade` (the Job migrates, then pods roll with `maxUnavailable=0`). Compose: `docker compose ... up --build -d` (the `migrate` service runs first).
4. Smoke test: `/actuator/health/readiness`, sign in, post and reverse a test journal in a test company code, outbox backlog is draining (Admin Console > System).
5. Rollback: application rollback (`helm rollback`) is safe only if the migrations were expand-only; otherwise restore the snapshot. Posted financial data is immutable: never "fix" by editing rows.

## 10. Disaster recovery runbook (region or site loss)
Targets to agree with the business (not promises of this software): RPO = replication lag of the database copy and of the bucket copy; RTO = time to restore plus start.
1. Declare the incident; freeze changes; announce the downtime.
2. Database: promote the cross-region replica (RDS read replica / Cloud SQL cross-region replica) or restore the latest PITR/base backup to the DR region; note the recovery point.
3. Object store: point `STORAGE_*` at the replicated bucket (or restore the MinIO mirror).
4. Secrets: ensure the DR cluster has the same `JWT_SECRET` (local mode), `MFA_ENCRYPTION_KEY`, `CONFIG_TRANSPORT_KEY` and IdP settings.
5. Deploy: `helm upgrade --install` with the DR values (`MIGRATIONS_MODE=skip` unless the restored database is older than the image).
6. Verify: readiness, sign-in with MFA, ledger integrity check, latest document number per range matches expectation (gapless numbering: investigate any gap before posting), outbox drained.
7. Switch DNS; monitor error rate and the audit log; reconcile documents created after the recovery point with the business (some may need re-entry).
8. Post-incident: restore redundancy, record the measured RPO/RTO, update this runbook.

### Public career site (HCM-009)
The SPA route `/careers/{slug}` is served by the front-end nginx like any other client route (same CSP: the page and its form post stay same-origin). Its unauthenticated API is `/api/public/careers/**` (`@PublicEndpoint`, listed in `PermissionLintTest`). `frontend/nginx.conf` gives it its own location: a stricter per-IP limit (`zone=careers`, 20 requests/min, burst 10, 429 on excess; the application adds its own page/apply/slug limits), a 256 KB body limit, and `X-Forwarded-For` overwritten with `$remote_addr` (the application trusts the first entry when `CAREERS_TRUST_PROXY` is on, so it must not be client-supplied). The Helm ingress already routes `/` to this nginx; its `limit-rps` annotation applies on top. Behind a load balancer or ingress, `$remote_addr` is the proxy: add `set_real_ip_from <proxy CIDR>; real_ip_header X-Forwarded-For;` to the nginx server block, otherwise all applicants share one bucket. Not built: CAPTCHA, uploads (A-226). Not verified: nginx config was not syntax-checked here (no nginx binary), nor run behind a real ingress.

## 11. Hardening checklist
- [ ] TLS everywhere; HSTS at the ingress/load balancer; TLS 1.2+ to PostgreSQL (`sslmode=require` or `verify-full`) and to the object store.
- [ ] OIDC with enforced MFA; no `local` mode on the internet; unique `JWT_SECRET`/`MFA_ENCRYPTION_KEY`/`CONFIG_TRANSPORT_KEY` in a secret manager; rotate on a schedule and after staff changes.
- [ ] `BOOTSTRAP_ADMIN_PASSWORD` used once, then the bootstrap account disabled or its password changed; `DEMO_DATA=false`.
- [ ] Management port 8081 not routed by any ingress; NetworkPolicies enforced by the CNI; the database accepts only the cluster's address range.
- [ ] Containers run as non-root with a read-only root filesystem and dropped capabilities (the chart sets this; the compose file sets `read_only`).
- [ ] Image scanning in CI (Trivy/Grype), pinned image digests, signed images, SBOM; `minio/minio:latest` replaced by a tested release tag.
- [ ] nginx security headers and CSP verified in a browser after OIDC is configured; rate limits tuned to your user count (`frontend/nginx.conf`: sign-in 10/min per IP, API 30/s).
- [ ] AI: no provider enabled unless approved (A-62); if enabled, data classes minimised and the NetworkPolicy egress limited to the provider.
- [ ] Database roles: runtime user without DDL rights once migrations run in the Job (`MIGRATIONS_MODE=skip` replicas need only DML); separate migration user (not implemented: the same user is used today).
- [ ] Audit log shipped off-box; alerts on 5xx rate, readiness flaps, outbox backlog, failed logins and lockouts.
- [ ] Independent security review of `SecurityConfig` and the permission checks (A-60) and a penetration test before any internet exposure.
- [ ] Restore test performed and timed (section 8).

## 12. What to verify first on a real system
1. `mvn verify` passes; the app starts under real Spring; `/actuator/health/readiness` is UP on 8081 and 8081 is not reachable via the ingress.
2. Two replicas started together migrate cleanly; stop one mid-job and see the other take the job.
3. `helm lint`, `helm template | kubeconform`, `terraform validate`, then a dev-environment apply.
4. S3 (MinIO first), GCS and IRSA/Workload Identity against the real services: the adapters have only met local fakes.
5. OIDC sign-in end to end with the supplied realm (see approval A-242 on the MFA claim).
