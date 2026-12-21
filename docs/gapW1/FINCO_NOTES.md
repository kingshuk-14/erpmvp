# Wave 1 FI/CO/PS notes (branch gapW1-fin-co-ps)

Migrations used: none (new data are reference kinds and existing document types).
Tests: full suite 1325 passed, 0 failed, 239 classes (baseline 1295 / 234); vitest 324; Playwright w1pages 18, a1pages 19, b2pages 42, 0 fail; pg-stores 39 Postgres classes incl. PostgresW1FinCoTest all passed; flyway-all (28 modules, 92 files), db-tests run.sh 24, platform.sh 62, fi-v2.sh 71 green. tx-mandatory-check: only the known WmOpsController.submit entry. No migrations used.

## Built (behind switches, default off, identical ledger when off)
- CO-005 CO follows FI period (`co.period.follow_fi`).
- CO-022 close checklist check CO_RUNS_COMPLETE (new SPI fi.api.CloseCheckProvider).
- CO-077 importers: CO_INTERNAL_ORDER, CO_OPENING_ACTUAL.
- FI-095 bank line to G/L item clearing (single, group, by hand), endpoint /api/finance/w1/bank/gl-items.
- FI report schedule (FI-140 scheduling): REPORT_SCHEDULE kind, importer FI_REPORT_SCHEDULE, job fi-report-schedule, CSV download, idempotent mail. Sources: trial balance, budget vs actual, CO cost-centre actuals, internal orders, plan lines (CO-064 plan export).
- CO-024 availability report with warn/error levels, year-end estimate, CSV export; CO variance PDF (CO-075 print part only).
- PS-013 budget by fiscal year (`PS_BUDGET_YEAR`); PS-056 MSP XML export; PS-053 WIP report respects project access; PS-052 importer tests and non-leaf WBS check.
- Known limitation fixed: WIP report bypassing project access.

- CO-080 scheduled period-end runs: job co-period-runs, reference kind CO_SCHEDULED_RUN (allocation sequence in order, or costing run of a plant with release NO, never released by the job), switch co.jobs.period_runs_enabled. ABC runs are not scheduled (typed driver quantities).
- CO-075 cost-rate change control: co.costrate.change_control; COST_RATE changes go through the FI master data change request (four eyes).
- CO-079 printable cost estimate PDF (GET /api/co/w1/estimates/{n}/pdf, co.costestimate.print); CO-003 reconciliation CSV download (/api/co/w1/reconciliation/export).
- FI-032 copy or mirror of a posted journal as a draft (fi.journal.copy_enabled, /api/finance/w1/journals/{n}/copy).
- FI-052 document-level intercompany reconciliation with IC_RESOLUTION explanations (/api/finance/w1/intercompany/reconciliation).
- FI-080 cash application rule choice (fi.ar.cash_rules) and a tolerance rule that only proposes (fi.ar.cash_amount_tolerance).
- UI: pages for all of the above through the generic report page (modules/w1/specs.js), Playwright e2e/w1pages.e2e.mjs.
- Importers: FI_REPORT_SCHEDULE, FI_IC_RESOLUTION, CO_SCHEDULED_RUN, PS_BUDGET_YEAR, CO_INTERNAL_ORDER, CO_OPENING_ACTUAL.

- PS-061/048/049 PSCONTRACT doc type (activate/close, rate card requirement `ps.contract.require_rate_card`), contract backlog report (/api/ps/w1/backlog), resource finder by skills (/api/ps/w1/resources). The sales-order to WBS link of PS-048 needs SD and is NOT built.
- CO-018 cycle method REPOSTING; CO-058 plans of several years (/api/co/w1/multi-year).
- CO-034 separate release step of cost estimates (COSTRUN transition release_estimates, perm co.costrun.release); CO-066 copilot tool co.explain_variance; CO-053 profitability targets (CO_PA_TARGET, /api/co/w1/pa-targets).
- FI-157 prior-year comparative trial balance; FI-161 copilot tool fi.explain_variance (HttpScenarioTest tool count 6 to 7).
- FI-019 accounts blocked for posting / marked for deletion (ACCOUNT_CONTROL, `fi.account.control_enabled`, enforced in PostingControlService for manual documents); FI-013 account groups (ACCOUNT_GROUP) and check report (/api/finance/w1/accounts/group-check).

## Not built (honest list)
FI-020, FI-022, FI-135, CO-011, CO-017, CO-057, CO-020/039/040/041/042, PS-006/047/050, FI-009/011/073/098/116/118, FI-136; PS-048 SO to WBS link; commitments (A-1704/1707/1708) need mm.

## Not built (earlier list, superseded above)
- PS-015/CO-025 requisition commitments (A-1707), PO to internal-order commitments (A-1708), FI-136 commitment reporting by G/L, FI-013/019/020/022, FI-157, FI-135, FI-161, CO-011/017/018/057/058, PS-048/049/061, fiscal-year budget split beyond reporting.

## Touches outside fi/co/ps
- No mm files touched. The commitment SPI is co.api.CoCommitmentSource with a default empty implementation (NoCommitments); the purchasing module registers its own (A-1704).
- PermissionLintTest: extra set ENFORCED_IN_SERVICE_CODE_GAPW1_FINCO.

## Waiting on approval or CA/policy (skipped)
FI-003, 018, 021, 049, 060, 072, 100, 104, 112 (CA); FI-035 (A-1436); FI-115 (A-810/A-13 table unsigned); FI-055 and cash discount (A-1000); FI-082 dunning fees (A-1001); FI-002 account length (A-1002); CO-070 and depreciation to CO (A-1003).

## Integration (2026-12-11)
- A-1707 is built by the integration: the purchasing module registers the cost-centre commitment source (requisition and order lines; project commitments too). A-1708 (internal orders) and FI-136 by G/L account stay not built. See COMMERCIAL_NOTES.md.
