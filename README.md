# AlphaVyne ERP — Finance module (React + Spring Boot + PostgreSQL)

```
frontend/    React 18 + Vite: login, module launcher, Finance, Admin Console, AI panel   (npm run dev, port 5173)
             e2e/shell.e2e.mjs   Playwright browser check (needs a running backend serving frontend/dist)
backend/     Spring Boot 3.3 / Java 21 / JDBC / Flyway modular monolith (REST API, port 8080)
             src/main/java/.../fi/{api,internal}        Finance (restructured prototype)
             src/main/java/.../platform/{iam,org,config,masterdata,numbering,audit,ai,shell,security,common}
             src/main/resources/db/migration/<module>/  one schema + one Flyway history per module
             db-tests/            run.sh (fi invariants) and platform.sh (platform schemas + Jdbc SQL check) against real PostgreSQL
             standin/             stand-in build/test without Maven (see standin/README.txt)
deploy/      pgvector init script, Keycloak starter realm
docs/        ARCHITECTURE.md (contract), STATUS.md (what is verified), DECISIONS.md, backlog.csv
docker-compose.yml          dev: db + backend + frontend
docker-compose.onprem.yml   on-prem: pgvector Postgres + backend + frontend (+ Keycloak with --profile sso). Not run yet.
```

## Sign-in
Open the UI and sign in. User `admin`: the password is `BOOTSTRAP_ADMIN_PASSWORD` if set, otherwise a random one printed once in the backend log
at first start. With `DEMO_DATA=true`, demo users `fin.user` and `viewer` also exist (password `demo-password-123`, demo only).
Other settings: `JWT_SECRET` (>= 32 chars; empty = random per start), `AUTH_MODE` (`local` | `oidc`), `OIDC_ISSUER`, `OIDC_JWKS_URI`, `OIDC_AUDIENCE`, `CONFIG_TRANSPORT_KEY`.
The web UI supports local login only; OIDC mode currently serves API clients.

## Run it

**Docker (simplest)**
```bash
docker compose up --build        # open http://localhost:5173
```
**Without Docker** — needs Java 21, Maven, Node 20 and PostgreSQL 14+:
```bash
createuser alphavyne -P && createdb alphavyne -O alphavyne   # password: alphavyne (or set DB_PASSWORD)
cd backend  && DEMO_DATA=true mvn spring-boot:run   # Flyway creates the schema on start
cd frontend && npm install && npm run dev
```
Set `DEMO_DATA=false` (the default for the backend) to start with an empty ledger and just the chart of accounts.
Configuration: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `INITIAL_FISCAL_YEAR` (default 2026), `CORS_ORIGINS` (+ the sign-in settings above).

## What it does
* **Double entry, enforced twice** — in `LedgerService`/`DraftValidator` (Java) and again by PostgreSQL triggers:
  debits = credits checked at COMMIT, ≥ 2 lines, one side per line, active non-group accounts, open fiscal period,
  immutable posted rows (UPDATE / DELETE / TRUNCATE refused), one reversal per entry.
* **Integer paise** everywhere (`BIGINT`); floats are rejected by the API.
* **Ind AS and US GAAP ledgers from one set of postings** — entry scope `ALL | IND_AS | US_GAAP`; each account maps to a
  line in each framework. Schedule III (Div. II) layout for Ind AS; classified balance sheet / functional income statement for US GAAP.
* **Gapless numbering** (`JV/26-27/000001`, per type and fiscal year) and a **SHA-256 hash chain**. Postings are serialised by
  locking a single `ledger_head` row, so there are no gaps or forks under concurrency (throughput trade-off: one writer at a time).
* Indian fiscal year (Apr–Mar), monthly periods with close/reopen, audit log, chart-of-accounts maintenance.

## API (`/api/finance`)
| Method | Path | Notes |
|---|---|---|
| GET / POST | `/accounts` | POST validates the Ind AS + US GAAP line mapping |
| GET | `/periods` · POST `/periods/{id}/status` · POST `/fiscal-years` | |
| GET / POST | `/entries` | POST body: `{date,type,scope,narration,reference,lines:[{account,debit,credit,memo}]}` in paise |
| POST | `/entries/reverse` | `{number,reason,date?}` |
| GET | `/trial-balance?framework=&from=&asOf=` · `/general-ledger?framework=&account=&from=&to=` | |
| GET | `/statements/balance-sheet?framework=&asOf=` · `/statements/income-statement?framework=&from=&to=` | |
| GET | `/integrity` · `/audit` | `/integrity` re-hashes the whole chain (O(n)) |

Errors are always `{"errors": ["…"]}`: **422** business rule, **400** malformed request, **409** rejected by a database constraint.

## Evidence status — please read
Maven Central was unreachable where this was built, so **the Spring Boot application was never built with Maven or started**.
`docs/STATUS.md` is the authoritative, itemised record (compiled vs unit-tested vs PostgreSQL vs browser, with counts, and what is NOT verified).
Short form (stand-in evidence, not `mvn verify`): 140 backend tests pass under `backend/standin/build.sh` (javac + stand-ins for Spring), 24 + 48 checks pass on real PostgreSQL 16
(`db-tests/run.sh`, `db-tests/platform.sh`), 19 vitest tests pass, and 19 browser end-to-end checks pass against the stand-in harness.
First things to run on a normal machine: `cd backend && mvn verify`, then `docker compose up --build`.

### Regression command and evidence standard
`backend/db-tests/pilot-scenarios.sh` is the one command that runs the six pilot scenarios (procure-to-pay with TDS payable, order-to-cash with TDS receivable, project-to-margin, hire-to-onboard, timesheet-to-invoice with unbilled revenue, period close) on a real PostgreSQL 16 and writes `pilot-scenarios.json`, a human summary and a prefilled evidence block to `$OUT/regression`. It does not run under Maven or Spring. Every change records its evidence in the format of `docs/EVIDENCE_TEMPLATE.md`; the old "offline" and "stub" wordings for a stand-in run are banned (`deploy/lint/wording-lint.sh`).
