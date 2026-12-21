# Wave A1 (people and platform): build notes

Branch `gapA1-people-platform` (from main bd4eee8), worktree `alphavyne-erp-w41`. Rows: 17 HCM (`HCM_A1.csv`) and 26 platform (`PLATFORM_A1.csv`). **No backlog row is marked DONE** (coordinator decides); statuses below are what was built and verified by this builder. Approval items are in `PEOPLE_PLATFORM_APPROVALS.md` (A-1200..A-1209).

Verification used: the stand-in harness (`backend/standin/build.sh`, compiles the real sources against stubs; **not** Maven/Spring), real PostgreSQL 16 for the database tests (`db-tests/pg-stores.sh`, class `PostgresGapA1Test`), `jdbc-typed.sh`, `flyway-all.sh`, `tx-mandatory-check.sh`, vitest and `vite build`. Real Spring wiring (setter injection, component scan) is checked only by the harness' contract tests (`SpringContractTest`, `WiringTest`), not by a real boot.

## Migrations used
| Version | What |
|---|---|
| `ops` V1 (new module, schema `ops`) | job run history (bounded) |
| `notify` V1 (new module, schema `notify`) | templates, rules, inbox use the generic record table of the module |
| `hcm` V2 | lookup indexes on the JSONB record table (HCM-132, PLATFORM-132): employee, login, manager, timesheet week |
| `iam` | none (no V5 needed) |
Registered in `DatabaseMigrations.MODULES`, `db-tests/*.sh` module lists and `ModuleBoundaryTest.SCHEMA`. Every new status, enum value, type and kind lives in the JSONB record store, so no CHECK or column was added; the PostgreSQL scenario runs them for real. The hcm V2 index applies (flyway-all green) and the access path (`data ->> 'employee'` with the key as a parameter) is used by PostgreSQL only through custom plans: **not measured with EXPLAIN on volume** (unverified).

## HCM rows
| Gap | Built | Config keys (default) | Master data and screens | Tests | Remaining |
|---|---|---|---|---|---|
| HCM-035 | Leave adjustments (OPENING_BALANCE, TAKEN_BEFORE, GRANT, CORRECTION_ADD/SUBTRACT, ENCASHMENT), apply/reverse/cancel, never own balance, one opening balance per person/type/year; importer `LEAVE_BALANCE` (CSV template, rollback by reversal) | none | Leave balance adjustments (HCM menu); permissions `hcm.leaveadjustment.*`, `hcm.leavebalance.import` | HcmA1ScenarioTest part 1; PG | importer is covered by the build and the boundary/permission gates but has **no dedicated import scenario test** |
| HCM-037 | Half-day leave (`dayPart` FIRST_HALF/SECOND_HALF on a one-day request); balances in half-day units, output unchanged when flag off | `hcm.leave.half_day_enabled` (false) | leave request form | part 2 (off refuses, on counts 0.5) | hourly leave not built (half days only). Note: the `dayPart` field was missing from the document type in the first commit of this block, so half-day was unreachable until commit "dayPart field" |
| HCM-046 | Project-manager approval of the hours of their project (`pmapprove`/`pmreject`, project manager read from PS PROJECT.manager, read only) | `hcm.timesheet.project_manager_approval` (false) | timesheet actions | built in the build gate only | **no scenario test of the PM approval path**; needs a PS project fixture |
| HCM-047 | Activity types (config kind) and billable flag per timesheet line, stamped from the type | `hcm.timesheet.billable_required` (false) | Activity types under Module configuration; labelled demo seed | part 5 | |
| HCM-048 | Missing-timesheet report and reminder events (`hcm.employee.timesheet_missing`), UI page | none | Missing timesheets page; `hcm.timesheetcompliance.read/remind` | part 5 | reminder reaches people only through a notification rule |
| HCM-052 | Time evaluation (month, per person) and utilisation | `hcm.utilisation.standard_day_hours` (8) | pages Time evaluation, Utilisation | part 5 | |
| HCM-067 | Resignation: submit, manager approve (proposes last day), HR approve (notice shortfall needs waiver), complete (ends employment after last day, mandatory clearance tasks done), withdraw/reject | `hcm.notice.default_days` (0 = unset) | Resignations (HCM menu) | part 6 | completion after the last day is not exercised (clock fixed) |
| HCM-068 | Exit clearance tasks generated from templates (config kind CLEARANCE_TASK, empty by default); unowned templates listed on the resignation | `hcm.onboarding.fallback_assignee` (existing) | Clearance task templates | part 6 | |
| HCM-084 | Skills register (SKILL config kind, EMPSKILL with level, certification, expiry) and search | none | Employee skills, Skills search page; demo skills labelled | part 4 | |
| HCM-095 | Utilisation, bench and billable analytics | `hcm.utilisation.bench_below_pct` (25) | Utilisation page | part 5 | |
| HCM-097 | Ad hoc employee report with chosen columns and filters, CSV download (formulas neutralised); no pay/gender/identity columns | `hcm.reports.max_rows` | Employee report page; REPORT_DEF config kind | build gate; CSV writer used by RecordExportTest | no scenario test of `adHocCsv` itself |
| HCM-113 | Substitution: HCM `teamFor` extends a substitute's team with the delegator's team (leave, timesheet inbox and visibility) when workflow delegation is on | `workflow.delegation.enabled` (false) | Approvals page > My substitutes | HcmA1ScenarioTest.delegation; PG | the substitute still needs the decide permission (approval A-1208) |
| HCM-123 | Probation default (config only), confirm, extend, due list, daily reminder job (event `hcm.employee.probation_due`) | `hcm.probation.default_months` (0), `hcm.probation.warn_days` | Probation due page; employee actions | part 3 | |
| HCM-004 | Employee data changes can be routed through an approval chain | `hcm.approvals.employee_changes` (false) | chain admin | **not covered by a scenario test** (build gate only) | |
| HCM-038 | Optional holidays (`optional` flag), holiday importer `HOLIDAY`; no list shipped (A-1206) | none | Holidays config kind | build gate | importer has no dedicated scenario test; the West Bengal list must come from the owner |
| HCM-043 | Leave notifications through the notification framework (relations hcm.employee, hcm.employee_manager) | `notify.enabled` (false), `notify.email.enabled` (false) | Notification rules | NotifyScenarioTest (generic) | no HCM-specific default rules or templates shipped; admin writes them |
| HCM-124 | Notice period on the employee (`noticeDays`), default from configuration, shortfall check | `hcm.notice.default_days` | employee form | part 6 | |

## Platform rows
| Gap | Status | What | Config keys (default) | Tests | Remaining |
|---|---|---|---|---|---|
| PLATFORM-066 | Built | `X-Request-Id` accepted (A-Za-z0-9._- , 8..64) or generated; in MDC and log pattern, in error bodies (`requestId`), exposed to CORS; UI shows "Reference for support" | none | CorrelationIdTest, harness emulation | real-servlet behaviour unverified (harness filter emulation only) |
| PLATFORM-061, 064, 113 | Built | Admin Console > System: indicators, job list with last outcome, failure count, stale flag, history, run now (audited) | `ops.jobs.stale_after_intervals` (5) | OpsJobMonitorTest; PG | |
| PLATFORM-067, 121 | Partly | System indicators for outbox, mail, notifications and locked accounts (`iam.users.locked`) with thresholds; `ops/healthcheck.sh` unchanged | `iam.alerts.locked_users_warn` (1), `iam.alerts.locked_users_critical` (5) | IamIndicatorTest | no Micrometer business gauges, no shipped Prometheus rules, no SIEM feed (A-1209) |
| PLATFORM-116, 118 | Built | Notification framework: templates with placeholders and languages (config kinds), event rules, recipient relations, in-app inbox with bell and page, optional e-mail through the mail channel, dedup of at-least-once events, preview | `notify.enabled` (false), `notify.email.enabled` (false), `notify.default_language` | NotifyScenarioTest; PG | no shipped templates or rules (customer content); e-mail of HR content is A-1205 |
| PLATFORM-046 | Built | Chain step may name a relation (`hcm.employee_manager` offered by HCM); the request stores the resolved approver; unresolved = submit refused | `workflow.approver_by_relation.enabled` (false) | WorkflowFoundationsTest; PG | only one relation offered (manager); "manager's manager" not built |
| PLATFORM-024, 050 | Built | Delegation records (`workflow` schema), active-today substitute decides what the delegator could, recorded `onBehalfOf`; four eyes across person and substitute; maker never; revoke; UI on Approvals page | `workflow.delegation.enabled` (false) | WorkflowFoundationsTest; PG | A-1208 |
| PLATFORM-049 | Built | Reminder and escalation sweep job `workflow-escalation` (events `workflow.request.reminder/escalated`, once per level), escalated requests may be decided by holders of `workflow.approval.escalated` | `workflow.escalation.enabled` (false), `...reminder_after_hours` (24), `...escalate_after_hours` (72) | WorkflowFoundationsTest; PG | A-1207; job is opt-in through `alphavyne.jobs.names` |
| PLATFORM-059 | Built | `GET /api/records/export/{module}/{kind}` CSV (BOM, CRLF, formula neutralising, cap, audited), `RecordExportGuard` SPI (HCM refuses: use the Employee report), Export CSV button on lists when on | `records.export.enabled` (false), `records.export.max_rows` (5000) | RecordExportTest; PG | no XLSX writer (CSV only) |
| PLATFORM-075 | Partly | New importers: leave balances, holidays. Other objects on the row (open POs, open sales orders, projects/WBS, fixed assets, contracts, price lists, users/roles, approval chains) are **not** built | - | build gate | each needs its own owner module and posting rules (open documents post to the ledger) |
| PLATFORM-094 | Partly | Holiday importer and optional holidays; **no list shipped** (A-1206) | - | - | owner supplies the list |
| PLATFORM-131 | Script only | `ops/load-test.mjs` (ramp, hold, per-path percentiles, JSON report, exit code on targets, write mix off by default) | env vars documented in the file | syntax checked, refuses to run without BASE and password | **never run against a real deployment**; no numbers are claimed |
| PLATFORM-132 | Built, unmeasured | hcm V2 indexes | - | flyway-all green | see migrations |
| PLATFORM-129 | Docs | `docs/gapA1/DR_RUNBOOK.md` with roles, decision path, post-restore checks, empty drill log | - | - | first real drill belongs to the owner |
| PLATFORM-080 | Docs only | `docs/gapA1/CI_CD_PROMOTION.md`; no workflow added | - | - | A-1203; row stays open |
| PLATFORM-077 | Not built | needs a decision (A-1200) | | | |
| PLATFORM-054, 056 | Not built | large; font and layout decision (A-1201) | | | |
| PLATFORM-098 | Not built | needs a design decision on indexing personal data (A-1204) | | | |
| PLATFORM-101, 102, 106 | Not built | security model first (A-1202) | | | |

## Other fixes in this wave
- ADMIN_GUIDE and DEPLOYMENT said an Admin Console System section and a request id existed; they now do and the text describes them.
- `PermissionLintTest`: pinned authenticated-only list extended with `RecordsController.export/exportStatus` (permission is checked by `DocEngine.list`); service-enforced list extended with the importer and delegation/escalation permissions.
- `PostgresCloseTest` compile fix for the new `JobScheduler` constructor.

## Known gaps in verification
See the report: no real Spring boot, no Maven, Playwright runs listed there, no EXPLAIN on volume, no PM-approval or HCM-004 scenario, no dedicated importer scenarios.
