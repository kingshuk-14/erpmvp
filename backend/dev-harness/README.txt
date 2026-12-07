Offline verification harness (Maven Central unreachable). NOT a replacement for `mvn verify`.

  dev-harness/build.sh                      compile main sources against stubs/ (Spring, Flyway, JUnit APIs), compile tests, run all unit,
                                            architecture (permission lint, module boundary), wiring and HTTP-scenario tests with a mini JUnit runner.
                                            OUT=/tmp/avb by default. Prints per-class and TOTAL counts.
  db-tests/capture-sql.sh                   writes $OUT/sql.tsv: every SQL statement the Jdbc* repositories issue (harness.SqlCapture).
  db-tests/run.sh                           fi schema invariants on a scratch PostgreSQL database.
  db-tests/platform.sh [OUT]                platform schemas' guarantees + PREPARE of every captured statement.
  db-tests/fi-v2.sh                         Phase 1 FI schema (V2 migration, V1->V2 upgrade of legacy data, triggers, documents) on scratch PostgreSQL.
  db-tests/pg-stores.sh                     runs the REAL Jdbc fi stores against Postgres via the psql-backed JdbcTemplate stand-in (PgBackend;
                                            set BACKEND by the script). Proves SQL + row mapping, not the JDBC driver or Spring transactions.
                                            Classes: PostgresStoreTest PostgresDocTest PostgresP2PTest PostgresO2CTest PostgresSecurityTest PostgresAiTest PostgresPSTest PostgresCloseTest PostgresCoCostTest PostgresWave5Test PostgresWave6Test PostgresWave7Test PostgresMigrationTest.
  db-tests/cluster-lock.sh                  job-lock semantics (pg_try_advisory_xact_lock) with two and six concurrent real psql sessions on scratch PostgreSQL.
  db-tests/flyway-all.sh [db]               applies ALL module migrations in app.DatabaseMigrations.MODULES order into a fresh database (search_path = module schema,
                                            one transaction per file); fails on unlisted/missing module dirs, duplicate versions, bad file names. Emulation, not Flyway.
  db-tests/jdbc-typed.sh <argtypes>         re-PREPAREs the SQL the stores executed with the types pgjdbc would bind (String->varchar, Long->int8, Instant -> FAIL ...).
                                            Produce the file by running pg-stores.sh with AV_ARGTYPES=<file> (delete it first; it is appended to).
  dev-harness/tx-mandatory-check.sh         javap call graph: lists controller/AI-tool/runner entries that reach PostingApi.post/reverse (MANDATORY) or
                                            RecordStore.findForUpdate without a transaction opener. Expected: posting 0; rowlock 1 (WmOpsController.submit, deliberate, see ScanService).
  deploy/lint/helm-render-check.py          renders the Helm chart with a Go template renderer (needs go + PyYAML; not Helm) under 8 value sets and checks structure.
  Real-Spring contracts checked by plain reflection (harness.SpringContractTest, harness.JacksonContractTest): bean-name clashes, constructor choice, CGLIB
  proxyability, duplicate mappings, path variable binding, @Value keys vs application.yml, Jackson shapes. Classes are compiled with -parameters like the Boot parent.
  gen-openapi.sh                            writes docs/openapi/openapi.json from the real controllers (harness.OpenApiDump) and regenerates frontend/src/api/generated.
  java -cp $OUT/main:$OUT/test harness.HarnessMain $OUT/main ../frontend/dist 18080
                                            serves the REAL controllers over HTTP (in-memory stores) plus the built SPA; state lives in memory,
                                            so restart it before each browser e2e run.  Admin password: Harness-Bootstrap-Pw-1 (harness only).
  frontend/e2e/finance.e2e.mjs              Phase 1 Finance e2e (restart the harness first; needs PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers).
  frontend/e2e/shell.e2e.mjs                Playwright e2e against that server (BASE, ADMIN_PW, PLAYWRIGHT_MODULE env vars).

The harness proves: compiles, plain-Java logic, bean graph, permission/boundary rules, controller annotations, SQL validity.
It does not prove: Spring behaviour, Jackson, Flyway-on-boot, the JDBC driver or Spring transactions, security configuration (row mapping is covered only by db-tests/pg-stores.sh).
