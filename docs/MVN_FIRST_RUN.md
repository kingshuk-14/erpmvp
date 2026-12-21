# First real run: `mvn verify`, Spring Boot start, docker compose

Status: nothing in this repository has ever been compiled by Maven, started by Spring Boot, migrated by Flyway or run by Docker (A-11). Maven Central, Docker Hub and the Helm/Kubernetes toolchain were unreachable in the build environment. Waves 1 to 6 verified the code with the stand-in harness (`backend/standin`), real PostgreSQL scripts and static lint. This page is the runbook for the first real run and a triage table of the failures that are still plausible.

## 0. Prerequisites

- JDK 21 (`java -version` must say 21), Maven 3.9+, Docker with the Compose plugin (Testcontainers needs a Docker socket), network access to Maven Central.
- Run from `backend/` unless stated. Use a clean local repository the first time if you can: `-Dmaven.repo.local=/tmp/m2-first`.

## 1. Commands, in this order

| Step | Command | Expected |
|---|---|---|
| 1 | `cd backend && mvn -B -ntp dependency:resolve` | `BUILD SUCCESS`. Fails here = dependency/BOM problem only (table A). |
| 2 | `mvn -B -ntp -DskipTests compile` | `BUILD SUCCESS`, 657 main sources compiled. Fails here = source vs real library API (table B). |
| 3 | `mvn -B -ntp test-compile` | `BUILD SUCCESS`. |
| 4 | `mvn -B -ntp test` | Surefire runs the unit, architecture and wiring tests. `Tests run: N, Failures: 0, Errors: 0`. N is close to the harness count (653 in the harness, which also runs the harness-only classes; see section 5) but is not identical. |
| 5 | `mvn -B -ntp verify` | Same plus Testcontainers (`LedgerPostgresTest` with `PostgreSQLContainer`; needs a Docker socket and pulls its PostgreSQL image). `BUILD SUCCESS`. |
| 6 | `docker compose up --build` (repo root, dev file) | `backend` healthy; `curl -fsS localhost:8081/actuator/health/readiness` returns `{"status":"UP"}`. |
| 7 | On-prem: `MINIO_ROOT_USER=.. MINIO_ROOT_PASSWORD=.. DB_PASSWORD=.. JWT_SECRET=<32+ chars> MFA_ENCRYPTION_KEY=<32+ chars> BOOTSTRAP_ADMIN_PASSWORD=<12+ chars> docker compose -f docker-compose.onprem.yml up --build` | Same readiness check; `docker compose logs backend` shows 24 module schemas migrated. |
| 8 | Smoke: `curl -fsS localhost:8080/api/...` is protected; log in with the bootstrap admin (`docs/DEPLOYMENT.md`). | 401 without token, 200 with. |

What a good start looks like in the backend log (in this order): `Starting AlphavyneApplication` -> `The following 1 profile is active` (or none) -> one Flyway block per module (`Successfully applied N migration to schema "<module>"`, 24 modules, 35 migration files in total, 64 tables) -> `Tomcat started on port 8080` and `Tomcat started on port(s): 8081` (management) -> `Started AlphavyneApplication`.

Stop at the first red step; do not skip ahead. Send back what is listed in section 6.

## 2. What the offline checks already cover (so you can skip suspecting it)

- All 36 migrations apply in `DatabaseMigrations.MODULES` order to a fresh PostgreSQL 16 (`backend/db-tests/flyway-all.sh`; emulation of Flyway, not Flyway: checksums, `flyway_schema_history` and the Flyway 10 parser are not exercised).
- Every SQL statement the stores executed (258 distinct) prepares with the parameter types pgjdbc would bind (`backend/db-tests/jdbc-typed.sh`).
- Bean names, constructors, proxyability, duplicate mappings, `@PathVariable`/`@RequestParam` binding, `@Value` keys against `application.yml`, Jackson shapes of every controller return and request type (`SpringContractTest`, `JacksonContractTest`).
- No path from a controller, AI tool or runner reaches `PostingApi.post/reverse` (propagation MANDATORY) without a transaction (`standin/tx-mandatory-check.sh`, 0 of 667 entry points).
- Helm chart renders under 8 value sets with a Go template renderer, structure and environment names checked; nginx config passes `nginx -t` and a behaviour test; compose files pass `docker compose config`; Terraform HCL parses and references resolve.

## 3. Triage table: likely failures and fixes

### A. Dependency resolution (`dependency:resolve`)

| Symptom | Likely cause | Fix |
|---|---|---|
| `Could not find artifact ...:jar:` for one library with an explicit version | Version typo or a version not on Central | Check `mvnrepository`; explicit versions are `springdoc-openapi-starter-webmvc-api 2.6.0`, `logstash-logback-encoder 7.4`, Testcontainers/others via the Boot BOM. |
| `The following artifacts could not be resolved` behind a corporate proxy | Proxy/mirror settings | `~/.m2/settings.xml` mirror; not a code problem. |
| `NoSuchMethodError` / `NoClassDefFoundError` from logback/Jackson at start-up | `logstash-logback-encoder 7.4` with Boot 3.3's logback 1.5 and Jackson 2.17 | Raise it to `8.0` (it targets logback 1.5). Only matters with the `json-logs` profile. |
| `flyway-database-postgresql` not found | Flyway 10 split modules; the version comes from the Boot BOM | Do not pin; check that the Boot parent version is 3.3.x. |

### B. Compile errors

| Symptom | Likely cause | Fix |
|---|---|---|
| `cannot find symbol` on a Spring class or method | The hand-written stubs in `standin/stubs` are a subset and may differ from the real signature | Fix the call site to the real API; also correct the stub so the harness stays honest. Report the symbol. |
| `incompatible types` with `ResponseEntity`, `ProblemDetail`, `HttpStatusCode` | Stub vs Spring 6.1 return types (`ResponseEntity.getStatusCode()` returns `HttpStatusCode`) | Use `.value()`. |
| `reference to assertThat/assertEquals is ambiguous` | JUnit overloads (stub carries the 5.10 set) | Add a cast or an explicit type argument. |
| `-parameters` / `Name for argument of type ... not specified` at run time | Only if the compiler plugin is overridden | The Boot parent sets `-parameters`; do not override `maven-compiler-plugin` `<parameters>`. |

### C. Unit and wiring tests (`mvn test`)

| Symptom | Likely cause | Fix |
|---|---|---|
| Test passes in the harness, fails in Maven with a Mockito/Spring message | The harness `MiniContext` and `MiniJunit` do not implement the real extension model | Check that the test uses only plain JUnit 5; report the test name and message. |
| ArchUnit/Modulith test fails: `ModuleBoundaryTest` | The harness version scans classes by reflection and ignores test classes; ArchUnit imports `target/classes` including inner/anonymous types | Fix the offending dependency (never relax the rule); report the violation text. |
| Tests that need the clock/time zone differ | `user.timezone` of the machine | Tests use `Clock`; set `-Duser.timezone=UTC` to confirm, then report. |

### D. Spring start-up (`Started AlphavyneApplication` never appears)

| Symptom | Likely cause | Fix |
|---|---|---|
| `ConflictingBeanDefinitionException` | Two classes with the same simple name in different packages | Already fixed for the six known pairs (explicit `@Service("crmForecastService")` etc.). A new one: give it an explicit name. `SpringContractTest` fails on this. |
| `NoUniqueBeanDefinitionException` / `UnsatisfiedDependencyException` on a constructor | Two beans of one type, or an optional collaborator missing | Qualify with `@Qualifier`/`@Primary`, or inject `ObjectProvider<T>`. Send the message. |
| `Could not resolve placeholder 'X' in value "${X}"` | A `@Value`/`@ConfigurationProperties` key without default is missing from `application.yml` and the environment | Add it to `application.yml` with an env placeholder; `SpringContractTest` checks the keys it can see. |
| `Ambiguous mapping. Cannot map 'a' method ... already mapped` | Two controllers map the same path+method | Already tested for; send both method names. |
| `FlywayException: Found non-empty schema(s) without schema history` | Re-running against a database where tables were created by hand | Use an empty database (`docker compose down -v`). |
| `FlywayValidateException: Migration checksum mismatch` | A migration file was edited after it ran | Never edit a released migration; add a new version. |
| `Detected failed migration` / `syntax error` in one module | Flyway 10 parser vs our SQL (we run it through psql only) | Send the file name and message; the file applied under psql, so it is usually a `$$` or `;` splitting or placeholder (`${...}`) problem; escape or set `flyway.placeholderReplacement=false`. |
| `Schema ... does not exist` at first query of a module | `DatabaseMigrations` module list vs directory names | `flyway-all.sh` checks this; send the module. |
| `The bean 'dataSource' could not be registered` / two DataSources | Test slice or `Testcontainers` bean clashes | Only in tests; keep one `@ServiceConnection`. |
| `PGPASSWORD`/`password authentication failed` | `DB_PASSWORD` not exported to the container | Compose passes it; check the variable name in `docker-compose*.yml`. |
| `Failed to instantiate ... CGLIB` / `Cannot subclass final class` | `@Transactional` on a final class or method | Remove `final`; `SpringContractTest` covers the classes it can see. |
| `UnexpectedRollbackException` on a request that "handled" an error | An inner `@Transactional` proxy marked the transaction rollback-only while an outer method caught the exception | Make the inner call `REQUIRES_NEW` or stop catching; `ScanService.submit` is intentionally not `@Transactional` for this reason. |
| `No qualifying bean of type JwtDecoder` / issuer lookup fails at start | `OIDC_ISSUER` / `OIDC_JWKS_URI` set but unreachable | Start Keycloak first or leave `OIDC_ISSUER` empty for local accounts (`docs/DEPLOYMENT.md`); send the property values. |
| Warning about a derived MFA key, or an exception about the key length | `MFA_ENCRYPTION_KEY` unset (key derived from `JWT_SECRET`) or shorter than 32 characters | Provide 32+ characters; the variable now reaches `alphavyne.auth.mfa.encryption-key` (see `IamConfig`). |
| Port 8081 refused from the probe | `management.server.port` vs the probe port | Probes and Prometheus use 8081; the ingress never exposes it. |

### E. Runtime request errors after start

| Symptom | Likely cause | Fix |
|---|---|---|
| 500 on every unknown URL or wrong method | Catch-all handler used to swallow Spring MVC errors | Fixed: client errors (4xx) of `ErrorResponse` now keep their status (`ApiExceptionHandlerTest`). If it returns 500 again, send the log line. |
| `HttpMessageNotWritableException` / `InvalidDefinitionException` | A response type Jackson cannot serialise (record with extra getters, empty bean) | `JacksonContractTest` checks the shapes; send the type. |
| `PSQLException: operator does not exist: date >= character varying` or `column ... is of type jsonb but expression is of type character varying` | A string bound where PostgreSQL needs a typed value | `jdbc-typed.sh` covers executed statements; fix with `?::date` / `?::jsonb` / `CAST`, add a store test. |
| `PSQLException: Can't infer the SQL type to use for an instance of java.time.Instant` | `Instant` bound directly | Convert to `OffsetDateTime`/`Timestamp`; `jdbc-typed.sh` fails on this class. |
| `could not obtain lock` / lost updates in scheduling | `SELECT ... FOR UPDATE` in autocommit | Fixed for production-order scheduling (now `@Transactional`). |
| 403 for a user who should have access | Permission names vs the `permissions` lint | `PermissionLint` runs in both harness and Maven; send the endpoint and the token claims. |
| CORS errors from the SPA | `CORS_ORIGINS` | Set the SPA origin. |

### F. Docker and Compose

| Symptom | Likely cause | Fix |
|---|---|---|
| Backend image build fails at `mvn package` offline | Dockerfile resolves dependencies during build | Needs network on the builder; use a pre-populated `.m2` cache mount for air-gapped builders. |
| `Permission denied` writing `/data/objects` | Image runs as non-root | `STORAGE_LOCAL_DIR=/data/objects` is set in the image and the volume is owned by the app user; if you changed the user, chown the volume. |
| `minio-init` loops or `mc: command not found` | `minio/mc` image tag or entrypoint change | Pin a tested release tag of both images; the minio service health check is `mc ready local`; if the server image you pinned has no `mc`, switch to a `curl`/`wget` probe of `/minio/health/live`. |
| Keycloak starts but admin login fails | Keycloak 26 reads `KC_BOOTSTRAP_ADMIN_*`, 25 reads `KEYCLOAK_ADMIN*` | Compose sets both; set only one pair if the image rejects unknown names. |
| Frontend container restarts | nginx template variables not substituted | `nginx -t` inside the container; the image templates `/etc/nginx/templates/default.conf.template` with `BACKEND_URL`. `/healthz` answers `ok`. |
| Healthcheck stays `starting` | Backend start takes longer than the interval on 2 CPUs | Raise the healthcheck `retries`/interval; 24 module migrations run on first start. |

### G. Helm, Terraform

| Symptom | Likely cause | Fix |
|---|---|---|
| `helm template` error `did not find expected ...` | YAML or template whitespace | The renderer used here is not Helm; send the error and template name. |
| Migrate Job fails to start: `serviceaccount "..." not found` | Hooks run before the chart ServiceAccount exists | Job uses `default` with no token; install with release name `alphavyne` so the IRSA/Workload Identity service-account name matches (`docs/DEPLOYMENT.md`). |
| `kubeconform` rejects a resource | API version for your cluster | Send the cluster version. |
| `terraform validate` error on a provider argument | Provider version drift | Pin the provider version and send the message; HCL syntax and references already pass. |

## 4. Rules for fixing what you find

- Fix the code or configuration, never the check: do not delete or loosen an ArchUnit rule, the permission lint, a migration checksum or a test to get green.
- Each fix gets a test or a harness contract that would have failed before it.
- Never edit an applied migration; add a new version file in the same module directory (`V<n>__name.sql`, next free number).

## 5. Why the test counts differ

The harness runs 120 classes (653 tests) with its own runner, including classes that exist only for it (`SpringContractTest`, `JacksonContractTest`, `Postgres*Test` driven by `psql`, HTTP scenarios). Maven runs what is under `backend/src/test` with Surefire: expect fewer tests and a different total. Compare per-class names, not the totals.

## 6. What to send back

1. The first failing step number and the command.
2. The last 60 lines of its output (`mvn -B -ntp ... 2>&1 | tail -60`), plus the first `ERROR` block (`grep -n "ERROR" -m1 -A15`).
3. For Spring start-up failures: the whole `Caused by:` chain, the active profiles and the environment variable NAMES set (not values).
4. For Flyway: the module, the file name and `docker compose exec db psql -U postgres -c "select * from <module>.flyway_schema_history"` if it exists.
5. `mvn -v`, `docker version`, the OS and CPU count.
6. If everything is green: the final `Tests run:` summary of `mvn verify`, the readiness JSON, and the time to start.

## 7. Gap waves A1 and A2: unproven under real Maven and Spring (2026-12-09)
The nine branches merged on 2026-12-09 (ledger dimensions, payables, GST, revenue and billing, finance and controlling, commercial, people and platform, tile standard) add 81 operations (543 to 624), new Spring beans, 21 Flyway files that were compiled and run only through the stand-in harness (1189 tests, 212 classes) and the psql bridge on PostgreSQL 16. Nothing of them has been through Maven, Spring wiring, Jackson, springdoc, Flyway or pgjdbc, so expect the same kinds of findings as in section 3 (table B and C) but more of them, concentrated in: the constructor injection of the services in `ps` (hooks with a second `@Autowired` constructor), `fi.internal.service.Gst*`, `sd.internal.service.ServiceBillingService`, `hcm.internal.service.LabourHoursService`; the Jackson shape of the new report DTOs; the OpenAPI schema names (`ps_internal_web_PsA1Controller_*`, `ps_internal_web_PsUtilisationController_*`); and Flyway version order (fi V19-V29 with V23, V24, V27 unused, ps V3-V7, sd V2-V3). The first full `mvn verify` should be run on this tree and every failure reported verbatim, as in section 6; do not treat a green harness run as evidence for these waves.

## WP-12 first-boot checks (cannot be proven by the stand-in harness)
1. Start with `SPRING_PROFILES_ACTIVE` unset and no JWT_SECRET: the context must abort with a DeploymentGuard message. Repeat for a short secret, equal keys, `APP_REPLICAS=2` with local auth, `MIGRATIONS_MODE=on-start`.
2. With `MIGRATIONS_MODE=skip` and the migration user as DB_USER: abort from DbRoleGuard before Flyway; with the runtime user: starts.
3. Run `ops/edge-check.sh` against the stack: management port exposure under real Spring Security.

## A-11: the gate and its sequence (wave 9)
Order: (1) `mvn verify`; (2) `docker compose -f docker-compose.onprem.yml up --build`; (3) Flyway migrates an empty database to head; (4) the P2P and O2C smoke runs on that stack; (5) only then write `docs/BUILD.md` from what actually worked.

Rules: report every failure verbatim (no paraphrase); no feature branch is merged while the build is red.

Owner: the engineering lead, accountable to the Chairman. Date: 19-Dec-2026. If it is still red on 19-Dec, the pilot date moves, not the gate.

## Platform wave 1 (integrated 2026-12-11): what a first Maven run adds to check
- New Flyway files: iam V5 and V6, ops V2, masterdata V3, privacy V1 and calendar V1 (two new schemas, registered in `DatabaseMigrations.MODULES`: now 30 modules, 102 files; `flyway-all.sh` is an emulation). Check the `flyway_schema_history` of `privacy` and `calendar` exist after boot, and that the runtime user can read them (roles.sql).
- New beans use constructor injection (`@Autowired(required=false)` setters are not wired by the stand-in harness, so a missing collaborator would show only under real Spring). Watch the start-up log for `SharedCalendarService` (named so because pp already has a `CalendarService` bean) and for the privacy `RetentionService`.
- OpenAPI grew by 44 operations (754 to 798; none removed); compare springdoc's output with `docs/openapi/openapi.json` and expect the same kind of ordering and naming differences as in the sections above.
