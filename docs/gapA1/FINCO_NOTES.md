# Wave A1 Finance and Controlling: notes per gap id

Branch gapA1-finance-controlling (worktree alphavyne-erp-w39). Not pushed, not merged.

Migrations used: fi V19 (a1_masterdata), fi V20 (a1_accruals), co V3 (a1_masterdata), co V4 (a1_allocation_repost), co V5 (a1_orders_reports), ps V3 (a1_utilisation). All additive (columns, CHECK and unique constraints only; each file names its rollback).

Common to all rows: every new control is behind a config key that defaults off, with a test that the ledger is identical when the flag is off. Reference kinds are stored as kind "ref.<NAME>" in fi.record, co.record or ps.record and are administered from Admin, Module configuration (create, edit, switch off, validation through the reference validators); each has a CSV importer (platform RefKindImporter pattern). No statutory value ships: patterns (IFSC, GSTIN) are empty by default.

Module placement (ModuleBoundaryTest): fi cannot depend on co, co cannot depend on hcm. FI-CO reconciliation therefore lives in co and reads fi through the fi.api interface ExpenseMovementQueries; utilisation lives in ps.

Tests: backend suite 1072 passed, 0 failed (188 classes) including ModuleBoundaryTest, PermissionLintTest, SpringContractTest. A1FinanceTest, A1ControllingTest, A1UtilisationTest, A1AllocationTest, A1AccrualTest. PostgreSQL: PostgresA1FinCoTest (16 steps: fi V19, V20, co V3, V4, V5, ps V3 constraints, end-to-end reference service, change control); full pg-stores run 29 classes passed; jdbc-typed 376 statements 0 failed; flyway-all passes; run.sh 24, platform.sh 62, fi-v2.sh 71 passed. Frontend: vitest 287 passed, vite build ok, Playwright a1pages 8 and a11y 66 passed. tx-mandatory-check reports one finding in WmOpsController (wm, not touched by this wave).

## FI

FI-055 payment terms: BUILT except cash discount posting. Ref kind PAYMENT_TERM (days, baseline, instalments, discount tiers as data). Key fi.terms.master_enabled. Vendor and customer Finance data carry the term; payment run, ageing, dunning and the due schedule (GET /api/finance/a1/terms/due-schedule, fi.terms.read) use it. An instalment vendor is skipped by the payment run (fail closed). Cash discount posting NOT built: approval A-1000.

FI-114 and FI-074 customer and vendor finance data: BUILT. Validators for vendor, customer, ship-to (CUSTOMER_SHIPTO); fi.customer.gstin_pattern (empty = no check).

FI-002 account alias: BUILT (ACCOUNT_ALIAS, GET /api/finance/a1/accounts/resolve, fi.accountalias.resolve; unknown alias refused). Widening the code NOT built: A-1002.

FI-012 account maintenance: BUILT. PUT /api/finance/accounts/{code} (fi.account.update), deletion flag (fi V19 account.deletion_flag), audited; a flagged account refuses new postings.

FI-025 and FI-026 recurring and accrual engine: BUILT. Key fi.accrual.engine_enabled. Template fields interval, first and last period, method (percentage of base account, total spread), cost object tag. Endpoints accruals/due, accruals/run (fi.recurring.run), accruals/report (fi.accrualreport.read). A template whose amount cannot be determined is skipped with a reason. fi V20 constraints.

FI-082 and FI-074 dunning: BUILT for procedure per customer (fi.dunning.use_customer_procedure), carried level (fi.dunning.carry_level), computed interest recorded on the notice only (fi.dunning.compute_interest, fi.dunning.interest_day_basis), notice endpoint (dunning/{run}/notice, fi.dunningnotice.read). Posting fees or interest NOT built: A-1001.

FI-092 bank master: BUILT. HOUSE_BANK, BANK_ACCOUNT (must be an ASSET account; unique per company and account), fi.bank.require_master, fi.bank.ifsc_pattern.

FI-095 bank matching: PARTIAL. BANK_MATCH_RULE and fi.bank.extended_matching: matches against unmatched G/L postings, own transfers, rule parking; never posts. Matching of bank lines to G/L items beyond that (item-by-item clearing) not built.

FI-146 change control: BUILT. MASTER_CHANGE document (apply by a second person, permission fi.masterchange.apply), fi.masterdata.change_control; the audit event carries the change request.

FI-115 asset opening balances: NOT built (the existing AssetOpeningImporter and A-810 are unchanged; reject file, control totals and accumulated-depreciation sanity checks remain to do). Asset schedule (assets/schedule) and forecast (assets/forecast) reports were built under the asset gaps: fi.assetschedule.read.

FI-082 note on close: the key fi.close.require_co_runs was defined and then removed because no check was built.

## CO

CO-003 reconciliation: BUILT (GET /api/co/a1/reconciliation, co.reconciliation.read, tolerance co.reconciliation.tolerance).
CO-005 period lock: BUILT as ref kind PERIOD_LOCK, co.period.lock_enabled, guards for postings, reposts and plan lines. Following the FI period automatically NOT built.
CO-008, CO-029 cost element, cost centre and category masters, profit centre masters, segments, attributes, assignments with derivation: BUILT (COST_ELEMENT, CC_CATEGORY, PC_SEGMENT, PC_ATTR, PC_ASSIGNMENT; keys co.costelement.enforce, co.costcentre.enforce_master, co.profitcentre.derive, co.profitcentre.dummy; GET profit-centre/resolve, co.profitcentre.resolve).
CO-010, CO-013, CO-014 statistical key figures and allocations: BUILT (STAT_KEY, STATVALUES document co.statvalues.post, allocation cycle bases, element ranges, additional senders, fixed amounts, test run co.allocrun.test, sequences ALLOC_SEQUENCE with check co.runcheck.read; co V4).
CO-016 cost reposting: BUILT (COREPOST, co.corepost.post, co.repost.allow_statistical; reverse and repost only, never edits).
CO-012 line items and period report: BUILT (co.lineitems.read, co.periodreport.read, REPORT_VARIANT; co V5).
CO-022 allocation order: BUILT as the sequence check; the close-checklist item NOT built.
CO-023 internal order type, TECO, parent, validity: BUILT (ORDER_TYPE, status TECO, co.order.enforce_types; co V5).
CO-055 planning: BUILT (COPLAN version, co.plan.multi_version, plan period lock).
CO-047 project budget availability: NOT built. CO-070 depreciation to CO: NOT built (A-1003). CO-077 import: BUILT for the new masters, cost centres, cost rates, activities and drivers (11 importers); internal orders and opening actuals importers NOT built.

## PS

CO-048 utilisation: BUILT (UTIL_CATEGORY, GET /api/ps/a1/utilisation, ps.utilisation.read, ps.utilisation.hours_per_day, 0 = unset; ps V3).

## UI

One generic read-only report page (frontend/src/modules/a1/A1Reports.jsx) on the existing Card, PageHeader and table classes: finance asset-schedule, asset-forecast, due-schedule, accrual-report; co reconciliation, line-items, period-report; ps utilisation. Reference kinds appear on the existing Module configuration admin screens. No new tile styles. Dedicated forms (dunning notice, alias resolve, accruals run, test run, repost, stat values) use the generic document pages only; no bespoke screens.

## Unverified

OpenAPI regeneration is done as the last step (see the final report). Real browsers other than Chromium and the real pgjdbc driver were not used (stand-in only). The page layouts were checked for loading and accessibility, not with realistic data volumes.
