# AlphaVyne deployment guide

Scope: running the same two images (back end, front end) on **one target: AWS `ap-south-1` (Mumbai) or on-premises with MinIO** (A-240, A-243: one production and one staging environment in one India region, or one on-premises site). Azure is not a target and not documented (removed in wave 8, WP-12); Google Cloud is not a pilot target (section 5). **Read the status box first.**

> **Wave 8 / WP-12 (2026-12-07): security and deployment hardening.** Added and tested on the offline stand-in harness, PostgreSQL 16 and the real nginx 1.24 binary (not under Maven or real Spring): start-up refusals (section 2a), separate migration and runtime database users (section 2b), the edge checks (section 4), the AI egress policy (`docs/security/AI_EGRESS_POLICY.md`), RPO/RTO targets and a restore drill (section 8). What only a real boot can prove is listed in section 2a and in `docs/STATUS.md` (wave 8).
>
> **Status of this guide (2026-11-26).** Written from the code and configuration, not from a running system. Verified: the Java seams (object storage, secret references, cluster-safe jobs) by unit tests against local fakes and, for the lock, against real PostgreSQL sessions; `docker compose config` accepts both compose files. **Not verified:** `mvn verify`, the back end under real Spring and Spring Security, Flyway on boot, any container build or start, `helm lint/template` and `terraform validate` (neither CLI was available), any real cloud service, Keycloak with the supplied realm, the GitHub Actions workflow. Treat the first real deployment as the test of everything below. Section 11 lists what to check first.

## 1. Architecture at run time
- **backend** (Spring Boot, port 8080 API, port 8081 management: health and Prometheus) and **frontend** (nginx, port 8080: serves the SPA, proxies `/api` to the back end, security headers, rate limits). Stateless apart from the database and the object store.
- **PostgreSQL 16** with the `vector` extension. One schema per module; Flyway runs per schema (`app.DatabaseMigrations`).
- **Object store** for documents, attachments and the PLM vault: S3 (AWS S3 in `ap-south-1`) or MinIO on-premises (`STORAGE_BACKEND=s3`), or a local disk for a single host. (A Google Cloud Storage adapter exists in the code but is not a pilot target and has only met a fake server.)
- **Identity**: for the pilot, **local accounts** (HS256 tokens, mandatory TOTP MFA including administrators, A-60/A-09) on **one replica**. **OIDC is mandatory before more than one replica or any internet-facing deployment**; the application enforces this at start-up (section 2a). Browser OIDC sign-in stays parked behind `AUTH_MODE=oidc` (A-242); when enabled the IdP must assert MFA (A-61), the SPA requests step-up `acr_values`, keeps no refresh token, and the IdP origin goes into the front end's CSP (`IDP_ORIGIN`).
- **AI**: default-deny. Nothing leaves the network until an administrator enables a provider and the data classes it may receive (A-62). A NetworkPolicy in the chart is the second lock.

## 2. Configuration reference (environment variables)
Every setting has a default in `backend/src/main/resources/application.yml`. Secrets are never values in configuration: either a plain environment variable fed from a Secret, or a **secret reference** (`env:`, `file:`, `aws-sm:`, `gcp-sm:`, `azure-kv:`, `vault:`; see `platform.secrets.api.SecretRefs`).

| Area | Variables |
|---|---|
| Database | `DB_URL`, `DB_USER`, `DB_PASSWORD` (the **runtime** user, DML only; the migration job gets the migration user's values under the same names, section 2b) |
| Auth | `AUTH_MODE` (local\|oidc), `JWT_SECRET` and `MFA_ENCRYPTION_KEY` (**both mandatory outside the `dev` profile**, >= 32 characters, different from each other; a literal from the environment or a secret reference such as `env:`/`file:`/`aws-sm:`), `BOOTSTRAP_ADMIN_PASSWORD`, `OIDC_ISSUER`, `OIDC_JWKS_URI`, `OIDC_AUDIENCE`, `OIDC_USERNAME_CLAIM`, `OIDC_MFA_ACR_VALUES`, `OIDC_MFA_AMR_VALUES`, `OIDC_AUTO_PROVISION` |
| Object storage | `STORAGE_BACKEND` (local\|s3\|gcs); S3: `STORAGE_S3_BUCKET`, `_REGION`, `_ENDPOINT` (MinIO), `_PATH_STYLE`, `_ACCESS_KEY_REF`, `_SECRET_KEY_REF`, `_SESSION_TOKEN_REF` (empty refs = AWS credential chain: env keys, then EKS IRSA); GCS: `STORAGE_GCS_BUCKET`, `_ENDPOINT`, `_TOKEN_REF` (empty = metadata server / Workload Identity); local: `STORAGE_LOCAL_DIR` |
| Secret backends | `SECRETS_FILE_DIR`, `AWS_REGION`, `SECRETS_AWS_ENDPOINT`, `SECRETS_AWS_STS_ENDPOINT` (the pilot targets: environment, mounted file, AWS Secrets Manager). Other reference schemes exist in the code (`vault:`, `gcp-sm:`, `azure-kv:`) but are not supported or tested for the pilot. |
| Jobs | `JOBS_ENABLED`, `JOBS_NAMES` (`outbox-dispatch` is the only job on for the pilot; `src-risk-refresh`, `src-scorecards`, `mm-reorder` stay off, A-244) |
| Migrations | `MIGRATIONS_MODE` = `on-start` (default) \| `skip` \| `only` |
| Operations | `MANAGEMENT_PORT` (8081), `SHUTDOWN_TIMEOUT` (30s), `SPRING_PROFILES_ACTIVE=json-logs`, `JAVA_TOOL_OPTIONS`, `CORS_ORIGINS`, `FORWARD_HEADERS_STRATEGY`, `HTTP_TIMEOUT_SECONDS` |
| Deployment guard (WP-12) | `SPRING_PROFILES_ACTIVE` (`dev` switches the start-up checks OFF: development only, never set it for real data), `APP_REPLICAS` (number of back-end replicas; Helm sets it from the HPA maximum), `INTERNET_FACING` (`true` refuses local accounts) |
| AI egress (WP-12) | `AI_EGRESS_OVERRIDE_DATA_CLASSES` (empty = only BUSINESS_DATA may leave; naming `PERSONAL_DATA` / `FINANCIAL_DATA` here is an audited override), `AI_EGRESS_PRIVATE_HTTP_HOSTS` (host names accepted for a plain-http AI endpoint besides loopback/private literals) |
| Jobs scope (WP-12) | `MM_REORDER_PLANT`, `MM_REORDER_COMPANY_CODE` (both required, one value each, if `mm-reorder` is ever listed in `JOBS_NAMES`) |
| Front end | `BACKEND_URL`, `IDP_ORIGIN` (origin of the OIDC provider for the CSP; empty for local logins) |
| Config transport | `CONFIG_TRANSPORT_KEY` (>= 32 chars; signed export/import of configuration), `CONFIG_FOUR_EYES` |

## 2a. Start-up refusals (WP-12)
The back end refuses to start (the Spring context aborts before the server accepts a request) when, **outside the `dev` profile** (no profile at all counts as not dev): `JWT_SECRET` or `MFA_ENCRYPTION_KEY` is missing, shorter than 32 characters, has fewer than 8 distinct characters, or they are equal; local accounts are combined with `APP_REPLICAS > 1` or `INTERNET_FACING=true`; `MIGRATIONS_MODE` is `on-start`; the process runs `skip` but its database user can run DDL (section 2b); a job in `JOBS_NAMES` reports a configuration problem (`mm-reorder` without a plant and company code); a secret *reference* cannot be resolved (this one also in `dev`). The random per-start JWT key and the MFA key derived from `JWT_SECRET` exist only in `dev`. Rules: `platform.common.deploy.DeploymentGuard` (unit-tested without Spring), `app.StartupGuard`, `app.DbRoleGuard`, `JwtConfig`, `IamConfig`; the Helm chart refuses the same combinations at render time.
**Proven (stand-in harness, no Spring):** each rule by unit test, the guard through the reflection bean graph (`WiringTest`), the database check on PostgreSQL 16 (`db-tests/db-roles.sh`). **Only a real boot proves:** that Spring calls these constructors and aborts on the exception, that `spring.profiles.active` is populated from `SPRING_PROFILES_ACTIVE` as assumed, that `DbRoleGuard` runs before Flyway, and that `JdbcTemplate` is injectable there.

## 2b. Database users (WP-12, A-246)
Three roles: the bootstrap/admin user (creates the database and roles; used by nothing at run time), the **migration user** (DDL; used only by the one-shot migration job, `MIGRATIONS_MODE=only`) and the **runtime user** (SELECT/INSERT/UPDATE/DELETE and sequence use only; every replica, `MIGRATIONS_MODE=skip`). `deploy/postgres/roles.sql` (idempotent) creates both and sets default privileges so tables the migration user creates later are usable by the runtime user. The on-prem compose file runs it on first start; on RDS run it once as the master user (`psql -v migrator=... -v runtime=... -v migrator_pw=... -v runtime_pw=... -f deploy/postgres/roles.sql`). **Existing database** (tables owned by the old single user): `REASSIGN OWNED BY <old> TO alphavyne_migrator;` then run `roles.sql`. Because posted ledger rows are protected by triggers owned by the migration user, the runtime user also cannot disable them. `DbRoleGuard` asks the catalogue (superuser, CREATE on database or schema, ownership directly or through role membership) and refuses to start a skip-mode replica that could run DDL.

## 3. Multi-replica behaviour
- **Background jobs** run through a PostgreSQL advisory lock (`pg_try_advisory_xact_lock`): on N replicas each job runs on one at a time and the lock is released if its holder dies. Jobs: `outbox-dispatch` (on by default), `src-risk-refresh`, `src-scorecards`, `mm-reorder` (opt in; the reorder job only creates DRAFT requisitions under a service principal holding `mm.pr.create`). `db-tests/cluster-lock.sh` proves the lock semantics with concurrent real sessions.
- **Flyway at start-up.** Flyway takes a PostgreSQL advisory lock on each schema's history table, so replicas that start together queue and the late ones find nothing to apply. The supported pattern outside development is `MIGRATIONS_MODE=only` in a one-shot Job as the migration user (the Helm pre-install/pre-upgrade hook and the compose `migrate` service) with replicas on `MIGRATIONS_MODE=skip` as the runtime user; `on-start` (the application migrating as its own user) is accepted only in the `dev` profile. Readiness is not reported until migration has finished. **Rolling upgrades need expand/contract migrations**: a migration must stay compatible with the previous version, because old and new pods run side by side. Do not rename or drop in the same release that stops using a column.
- **Sessions** are stateless bearer tokens. Local mode (HS256, one shared secret) is **single replica only**; the application and the Helm chart refuse local accounts for more than one replica or an internet-facing deployment. Use OIDC (asymmetric keys) before either (A-60).
- **Object store**: with `local`, the directory must be a shared volume (ReadWriteMany) when there is more than one replica; the chart refuses otherwise.

## 4. Health, shutdown, metrics, logs
- Management port 8081 (never published by the ingress or compose): `/actuator/health/liveness` (process only), `/actuator/health/readiness` (migrations done + database answers), `/actuator/prometheus`. The liveness group deliberately excludes the database so a database outage does not restart every pod.
- Graceful shutdown: `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase=30s`. Kubernetes: `preStop` sleep 10 s then SIGTERM; `terminationGracePeriodSeconds` 60 (must exceed both). The job scheduler stops on shutdown.
- Logs: set `SPRING_PROFILES_ACTIVE=json-logs` for one JSON object per line on stdout (logstash encoder). Default is plain text.
- **Edge verification (WP-12).** `deploy/lint/nginx-edge-check.sh` runs the real `frontend/nginx.conf` in nginx 1.24 in front of a stub back end: `/actuator/**`, `/management/**`, `/v3/api-docs` and `/swagger-ui` are 404 on the public port, the CSP carries only `'self'` plus `IDP_ORIGIN`, the sign-in rate limit answers 429, body limits answer 413 (16 KB sign-in, 256 KB careers, 2 MB API, 25 MB only for `/api/migration` and `/api/plm`), no `Access-Control-*` header is ever produced, the career-site proxy overwrites `X-Forwarded-For`. **Still unverified: whether Spring Security applies to the management port as intended** (the main filter chain permits all and decides per handler; the management port runs in its own context). `ops/edge-check.sh` is the check to run against the first real stack: public paths 404, API 401 without a token, and on the management port health UP while `env`, `beans`, `heapdump`, `configprops` and `loggers` are not exposed.
- **A WAF / CDN with bot protection is required before the customer portal or the career site is exposed to the internet** (WP-13, A-245). The nginx limits above are a floor, not a substitute. Do not publish either surface until one is in front.

## 5. Kubernetes (any cloud or on-prem): Helm
Chart: `deploy/helm/alphavyne`. Prerequisites: a cluster with an ingress controller, a managed or in-cluster PostgreSQL 16 with `CREATE EXTENSION vector` allowed, an object store, an OIDC provider (or local mode), TLS certificates (cert-manager or your CA).
1. Create secrets (never in `values.yaml`): `alphavyne-db` (`DB_PASSWORD`), `alphavyne-app` (`JWT_SECRET`, `MFA_ENCRYPTION_KEY`, `BOOTSTRAP_ADMIN_PASSWORD`, `CONFIG_TRANSPORT_KEY`), optionally the S3/GCS credentials. Use External Secrets Operator, Sealed Secrets or your cloud's CSI driver.
2. Install: `helm upgrade --install alphavyne deploy/helm/alphavyne -n alphavyne --create-namespace -f my-values.yaml`. Keep the release name `alphavyne`: the chart's ServiceAccount is `<release>-alphavyne`, which is the name the Terraform IRSA / Workload Identity trust (`k8s_service_account`, default `alphavyne-alphavyne`) is bound to; another release name needs `serviceAccount.name` or that variable changed. The migration Job runs first (pre-install/pre-upgrade hook).
3. Values to set: `database.url`, `auth.oidc.*`, `storage.*`, `ingress.host`, `serviceAccount.annotations` (IRSA role or GCP service account), `networkPolicy.databaseCidrs`, image repositories/tags. AI egress: `networkPolicy.ai.egress=true` plus `networkPolicy.ai.cidrs` only if a provider is approved.
4. Autoscaling (CPU HPA, min 2, max 6), PodDisruptionBudget, topology spread and a non-root read-only-root-filesystem security context are on by default.
**Not validated:** no `helm lint` or `helm template` has been run (no Helm binary); the templates were only checked for balanced blocks. Run both and `kubeconform` first.

### AWS `ap-south-1` (EKS + RDS + S3): one production and one staging environment (A-243)
`deploy/terraform/aws` (VPC, EKS with IRSA, RDS PostgreSQL 16 with managed master password, S3 with versioning and SSE, IAM role for the back end). Apply, then feed the outputs into the Helm values (`terraform output helm_values_hint`). The back end obtains S3 credentials from IRSA (STS web identity; tested only against a fake STS), so no access keys exist. `CREATE EXTENSION vector;` once as the master user. Sync the RDS-managed secret into `alphavyne-db` (External Secrets).
### Not pilot targets
Google Cloud (`deploy/terraform/gcp`, the GCS adapter) remains in the repository as an unverified starting point; it is **not** a supported pilot target (A-240) and nothing in this guide depends on it. **Azure is not supported and has no instructions here**: there is no Azure Blob backend, no Azure Terraform and no Key Vault support for the pilot.

## 6. On-premises with Docker Compose
`docker-compose.onprem.yml`: PostgreSQL (pgvector), MinIO (+ bucket creation), one-shot `migrate`, back end, front end, optional Keycloak (`--profile sso`). Set `DB_PASSWORD`, `JWT_SECRET`, `MFA_ENCRYPTION_KEY`, `BOOTSTRAP_ADMIN_PASSWORD`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` (the file refuses to start without them). Air-gap: build on a connected machine, `docker save`/`load` the images (including pgvector, minio, mc, keycloak). Put a TLS-terminating reverse proxy in front (bind the front end to localhost, `BIND_ADDRESS`) and send `X-Forwarded-Proto`. Single host: no high availability; see section 8 for backup. Keycloak runs in `start-dev` mode here: for production use `start`, TLS, a hostname and an external database.
### OIDC with Keycloak (supplied realm `deploy/keycloak/alphavyne-realm.json`)
Public client `alphavyne-web` (authorization code + PKCE S256, no secret), redirect URI `${PUBLIC_URL}/` (the app uses hash routing and a redirect URI may not carry a fragment, so the IdP returns to the site root with `?code=&state=`), audience mapper `alphavyne-api`, TOTP forced as a default required action. Back end: `AUTH_MODE=oidc OIDC_ISSUER=<issuer> OIDC_AUDIENCE=alphavyne-api`. **MFA assertion caveat:** Keycloak does not emit `amr` by itself; the realm adds a fixed `amr: ["pwd","otp"]` claim, which is only true while the realm's browser flow requires OTP for every user (all users must have configured TOTP). Have this reviewed, or switch to a step-up/LoA flow and set `OIDC_MFA_ACR_VALUES` (A-242). In the front end add the IdP origin to the CSP `connect-src` and `form-action` in `frontend/nginx.conf`.

## 7. Object storage options
| Backend | Use | Notes |
|---|---|---|
| `s3` | AWS S3 (`ap-south-1`), MinIO on-premises | SigV4 implemented in the application; no multipart (objects are held in memory), no SSE-KMS headers; bucket-level encryption still applies |
| `gcs` | Google Cloud Storage | not a pilot target; code exists, only met a fake server |
| `local` | single host | atomic writes; shared RWX volume for several replicas |
Files are content-addressed by SHA-256 (`platform.documents.api.BlobStore`) and the hash is verified on every read. **The PLM vault still stores blobs inside PostgreSQL** (it has not been switched to `BlobStore` yet to avoid a conflict with another branch; see merge notes in STATUS.md).

## 8. Backup and restore
What to protect: (1) PostgreSQL, (2) the object store, (3) secrets and keys (`JWT_SECRET`, `MFA_ENCRYPTION_KEY`, `CONFIG_TRANSPORT_KEY`: losing `MFA_ENCRYPTION_KEY` locks users out of MFA), (4) configuration exports.
- **PostgreSQL**: managed services: automated backups plus PITR (RDS retention 14 days and Cloud SQL PITR are set in the Terraform examples). Self-managed: base backups plus WAL archiving (pgBackRest or Barman), plus a nightly logical `pg_dump -Fc` for portability. Take a manual snapshot before every upgrade.
- **Object store**: bucket versioning is on in the examples; add cross-region replication for DR. MinIO: `mc mirror` to a second site, or bucket replication. Local: file-level backup of the volume taken with the database backup (blobs are immutable and content-addressed, so a slightly newer blob set than the database is safe; a blob missing for a recorded hash is not).
- **Configuration**: schedule a signed transport-bundle export from the Admin Console (needs `CONFIG_TRANSPORT_KEY`) and store it with the backups.
- **Targets (WP-12, A-247, proposed: the business must confirm): RPO 24 hours, RTO 8 hours.** Daily backups meet the RPO; with managed PITR it is minutes. The RTO is the time to restore the database and object store, start the back end with `MIGRATIONS_MODE=skip` and pass the checks below.
- **Drill script:** `ops/restore-drill.sh` backs up a PostgreSQL 16 database, restores it into a scratch database, and checks table counts, the ledger hash chain and row-level samples. **Evidence (2026-12-07, stand-in harness, small demo data set, one host):** restore 2 s, whole drill about 37 s, all checks PASS. This measures the database step only on a tiny data set; it says nothing about production volume, the object store, network transfer or the application start. The real RTO must be measured by the quarterly test on production-size data.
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
- [ ] Pilot: local accounts with TOTP MFA on one replica, not internet-facing (enforced at start-up). Before more replicas or the internet: OIDC with enforced MFA; unique `JWT_SECRET`/`MFA_ENCRYPTION_KEY`/`CONFIG_TRANSPORT_KEY` in a secret manager; rotate on a schedule and after staff changes.
- [ ] `BOOTSTRAP_ADMIN_PASSWORD` used once, then the bootstrap account disabled or its password changed; `DEMO_DATA=false`.
- [ ] Management port 8081 not routed by any ingress; NetworkPolicies enforced by the CNI; the database accepts only the cluster's address range.
- [ ] Containers run as non-root with a read-only root filesystem and dropped capabilities (the chart sets this; the compose file sets `read_only`).
- [ ] Image scanning in CI (Trivy/Grype), pinned image digests, signed images, SBOM; `minio/minio:latest` replaced by a tested release tag.
- [ ] nginx security headers and CSP verified in a browser after OIDC is configured; rate limits tuned to your user count (`frontend/nginx.conf`: sign-in 10/min per IP, API 30/s).
- [ ] AI: no provider enabled unless approved (A-62); if enabled, data classes minimised and the NetworkPolicy egress limited to the provider.
- [ ] Database roles: done in WP-12 (section 2b): separate migration and runtime users, and `DbRoleGuard` refuses a skip-mode replica whose user can run DDL. Check on the real database with `deploy/postgres/roles.sql` applied, and rotate both passwords.
- [ ] Break-glass: if the only administrator's password passes the 180-day limit, sign-in is refused. Recovery needs a second administrator (create one at pilot start), or the database owner resetting the password under change control (A-740). Do not disable the limit.
- [ ] Run `deploy/lint/secrets-lint.sh`, `deploy/lint/nginx-edge-check.sh` and `ops/edge-check.sh` (against the real stack) before go-live; put a WAF / CDN in front before the customer portal or career site is exposed.
- [ ] Audit log shipped off-box; alerts on 5xx rate, readiness flaps, outbox backlog, failed logins and lockouts.
- [ ] Independent security review of `SecurityConfig` and the permission checks (A-60) and a penetration test before any internet exposure.
- [ ] Restore test performed and timed (section 8).

## 12. What to verify first on a real system
1. `mvn verify` passes; the app starts under real Spring; `/actuator/health/readiness` is UP on 8081 and 8081 is not reachable via the ingress.
2. Two replicas started together migrate cleanly; stop one mid-job and see the other take the job.
3. `helm lint`, `helm template | kubeconform`, `terraform validate`, then a dev-environment apply.
4. S3 (MinIO first), GCS and IRSA/Workload Identity against the real services: the adapters have only met local fakes.
5. OIDC sign-in end to end with the supplied realm (see approval A-242 on the MFA claim).
