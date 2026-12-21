# Wave A2: ledger dimensions (A-1300)

Branch gapA2-ledger-dimensions, based on gapA1-finance-controlling a1ec87e. Decision A-1300 (Chairman, 2026-12-09): cost centre, profit centre, segment and project/WBS on every journal line; additive nullable columns, behind a flag that defaults to off, no history rewritten, supersedes A-824 for NEW postings only. Open decisions are in LEDGER_APPROVALS.md (A-1310 to A-1319).

## Migration
Only fi V21 (`db/migration/fi/V21__a2_ledger_dimensions.sql`): five nullable TEXT columns on fi.journal_line (cost_centre, profit_centre, segment, project_code, wbs_code), shape CHECK, hash_version CHECK widened to 1,2,3, a guard trigger (a dimension needs an entry with hash_version 3), five partial indexes, a shape CHECK for the LEDGER_DIM_RULE records. Rollback steps are in the file header. No other module has a migration.

## Flag and config (all data, none shipped on)
- `fi.ledger.dimensions.enabled` (default false; per company)
- `.default_profit_centre`, `.default_segment`, `.required.expense`, `.required.income`, `.practice_dimension` (which dimension is the practice), `.check_period_lock`
- Reference kind `LEDGER_DIM_RULE` (code = six-digit account): REQUIRED/OPTIONAL/FORBIDDEN per dimension plus defaultCostCentre/defaultProfitCentre/defaultSegment. CSV importer FI_LEDGER_DIM_RULE; admin screen from the RefKind pattern.
- Permission `fi.ledgerdim.read` (reports); rule maintenance uses the ledgerdimrule object permissions.

## Behaviour with the flag OFF
The ledger service strips dimensions before anything is stored or hashed. Lines, rows, hash version (2) and hash chain are byte-identical to today (test `flagOffLedgerIsIdentical`, plus the pinned v2 digest 813e02c5...). Controlling is unchanged. Reports by dimension return only "(none)". Reversals copy the dimensions of the original entry even if the flag has since been turned off (a reversal must mirror its original).

## Hash chain
v1 and v2 are unchanged and keep verifying (verification dispatches on the stored hash_version). v3 = the v2 encoding with the marker "v3" and, per line, cost centre, profit centre, segment, project and WBS ("-" when absent). `Hashing.versionFor(lines)` picks v3 only for an entry that has at least one dimension, so with the flag on an entry with no dimension is still v2. Closing entries carry no dimensions.

## Posting and derivation (flag on)
`PostingRequest` has an optional request-level `ledgerDimensions` and each `Item` an optional `ledger`; manual journal lines and the parked JV text (optional columns costCentre,profitCentre,segment,project,wbs) carry them too. Only what a line does not name is filled, in this order:
1. cost centre from the account rule default; project from the WBS
2. profit centre from the cost centre (CC_ASSIGNMENT), else from the project (PC_ASSIGNMENT), else the account default, else the configured default
3. segment from the profit centre master (PC_ATTR), else account default, else configured default
Then validation, failing closed: the master must exist and be active (cost centre and profit centre via co, project and WBS via ps; no provider for a kind means the posting is rejected), the cost centre must not be locked for actuals, the CO period must not be locked, REQUIRED dimensions must be present, FORBIDDEN ones must be absent. Request-level dimensions on a forbidden account are dropped silently; a dimension named explicitly on a line of a forbidden account is an error. WBS is stored as `<project number>/<WBS code>`.
Sources wired: goods issue to a cost centre or project (mm), service accrual (mm, aggregated by cost object when on), project billing (sd, project), manual journals.

## Reports (permission fi.ledgerdim.read)
GET /api/finance/a2/dimensions/profit-and-loss and /trial-balance, each with /export (JSON `{filename, mediaType, content}`, CSV, formula characters neutralised). Group by profit centre, segment, project or practice, filter by value; closing entries excluded; lines without a dimension appear as "(none)"; totals tie to the ledger (`tiesToLedger`). FI-CO reconciliation (GET /api/co/a1/reconciliation) gets a `byCostCentre` block when on and reports differences, it never adjusts.
UI: Finance > Reports > "P&L by dimension" (/finance/dimension-pl) and "Trial balance by dimension" (/finance/dimension-tb), on the existing generic report component with a CSV button.

## Not built
Ledger posting of project labour, WIP, unbilled revenue (A-1310); closing per dimension and balance sheet by dimension (A-1311); Controlling actuals from ledger lines (A-1312); document splitting (A-1313); segment disclosure content (A-1314); dimensions on AP invoice lines and goods PO lines (A-1315); dimension-driven account determination (A-1316); history reclassification (A-1317); currency translation of reports (A-1318); internal order (A-1319). Dimensions are not yet echoed on PostingResult.Line or PostingPreview.

## How to test
From backend/standin with your own OUT and DB_SUFFIX (e.g. OUT=/tmp/avb-x DB_SUFFIX=x):
- `./build.sh` (A2LedgerDimensionsTest 20, A2LedgerDimensionsPostingTest 2, ModuleBoundaryTest, PermissionLintTest)
- `../db-tests/pg-stores.sh` (includes PostgresLedgerDimensionsTest), `jdbc-typed.sh`, `flyway-all.sh`, `standin/tx-mandatory-check.sh`, `run.sh`, `platform.sh`, `fi-v2.sh`
- frontend: `npx vitest run`, `npx vite build`; Playwright `standin/run-e2e.sh a1pages a11y`

Results at hand-over: stand-in 1094 passed 0 failed (190 classes, baseline 1072); pg-stores 30 classes 0 failed; jdbc-typed 383 statements 0 failed; flyway-all ok; run.sh 24, platform.sh 62, fi-v2.sh 71 all passing; tx-mandatory-check shows only the existing WmOpsController rowlock finding; vitest 290 passed; vite build ok; e2e a1pages 11 and a11y 66 passed.
