# HCM gap waves B1 and B2: built, partly built, not built

Worktree branch `gapB1-hcm` (from main `d0fbfbf`). Payroll and statutory rows are approval-only (A-1600 to A-1624 in `HCM_APPROVALS.md`). Everything new is behind a switch that defaults to off and fails closed: with the switches off the HR module behaves as before (the existing HCM tests, 1281 of the baseline, still pass).

Migrations used: **hcm V3** (lookup indexes for the new kinds; additive). No iam, notify or ops migration. Storage of the new kinds is the generic `hcm.record` store.

Design in one paragraph: each cluster is a `DocType` file in `hcm/api` (`HcmB1OrgTypes`, `HcmB1TimeTypes`, `HcmB1ServiceTypes`, `HcmB1TalentTypes`, `HcmB1PrivacyTypes`), a service in `hcm/internal/service` that implements `KindService` (and `KindAddOn` where it adds rules to a kind another service owns: EMPLOYEE, POSITION, RESIGNATION), a switch per feature in `HcmB1Config` (`B1Gate` refuses a kind whose switch is off), visibility rules in `ScopeService`, and reports on `/api/hcm/b1`. Policy values (late time, hours earning a comp-off day, entitlements, bonus, limits) are configuration or data; none is built in.

## Built (Wave B1)

| ID | What | Switch(es) |
|---|---|---|
| HCM-002 | Effective-dated employee changes: future-dated job change becomes an EMPCHANGE applied by the daily job `hcm-scheduled-changes`; employee as of a date from the structured job history; headcount as of a date | hcm.effective_dating.enabled |
| HCM-006 | Job catalogue (JOB reference kind) on employee and position; optionally required | hcm.jobcatalogue.required |
| HCM-009 | Concurrent assignments with a time-share cap and allocation view | hcm.concurrent.enabled |
| HCM-019 | Rehire: new employee record linked to the earlier stint, original joining date kept, once per stint | hcm.rehire.enabled |
| HCM-020 | Mass change with dry run, cap and two-phase apply; importer EMPLOYEE_UPDATE | hcm.masschange.enabled, hcm.masschange.max_rows |
| HCM-022 | Rules engine: outcome SET (never identity or status fields) and @field comparison | hcm.rules.set_actions_enabled |
| HCM-023 | Custom employee fields, typed and validated, read level per field | hcm.custom_fields.enabled |
| HCM-024 | HR partner scope (department, cost centre, location, skip level) | hcm.scope.partner_enabled |
| HCM-026, 030 | Organisation unit tree with cycle checks, closing rules and history; organisation as of a date; importer ORGUNIT | hcm.orgunit.enabled, hcm.orghistory.enabled, hcm.orgunit.required |
| HCM-028 | Matrix, dotted-line and project reporting lines; visibility and, where set, decision rights for leave and timesheets | hcm.matrix.enabled |
| HCM-033 | Accrual rules by tenure band, grade and waiting months, replacing the flat entitlement | hcm.leave.accrual_rules_enabled |
| HCM-050 | Attendance records, regularisation, WFH and on-duty requests with manager decision, late mark, monthly attendance report; importer ATTENDANCE | hcm.attendance.enabled, hcm.attendance.late_after, hcm.attendance.max_regularise_days |
| HCM-060 | Referrals (duplicate candidate refused, bonus due from configuration), agencies, referral report | hcm.referrals.enabled |
| HCM-069 | Exit interview (HR and interviewer only), exit reasons, attrition report; interview scheduled when HR approves a resignation | hcm.exit_interview.enabled |
| HCM-075 | 360 feedback rounds with anonymous aggregate results above a minimum rater count | hcm.feedback360.enabled, hcm.feedback360.min_raters |
| HCM-077 | Project feedback on a team member and the performance-inputs report | hcm.project_feedback.enabled |
| HCM-078 | Improvement plans (one active per person; visible to the person, manager line and HR) | hcm.pip.enabled |
| HCM-082 | Curricula and learning plans | hcm.learning_plans.enabled |
| HCM-083 | Training requests with vendor and budget, optional budget check, training budget report | hcm.training_requests.enabled, hcm.training.budget_check |
| HCM-092 | Mentor profiles, mentoring pairs with capacity, mentor suggestions | hcm.mentoring.enabled, hcm.mentoring.max_mentees |
| HCM-096 | Workforce projection from plan scenarios (partly: headcount only, no cost) | hcm.workforce_forecast.enabled |
| HCM-108 | HR helpdesk cases with categories, service level, confidential cases, report | hcm.helpdesk.enabled, hcm.helpdesk.default_sla_hours |
| HCM-109 | Policies with acknowledgement requests, re-acknowledgement job, report | hcm.policy.enabled, hcm.policy.reack_days |
| HCM-110 | Announcements; anniversaries and opted-in birthdays (no year) | hcm.announcements.enabled, hcm.celebrations.enabled |
| HCM-122 | Headcount budget against filled heads | hcm.headcount_budget.enabled |
| HCM-125 | Issued assets; completing a resignation blocked while assets are held; importer EMPASSET | hcm.assets.enabled, hcm.assets.block_completion |
| HCM-126 | Employee lifecycle timeline (excludes salary, bank, grievance and improvement plans) | hcm.lifecycle_trail.enabled |

## Built (Wave B2, non-statutory parts)

| ID | What | Switch |
|---|---|---|
| HCM-013 | Bank accounts: own or HR, masked unless hcm.empbank.reveal, one primary, no format rule (differs by country) | hcm.bank.enabled |
| HCM-014, 015 | Typed contacts and addresses (primary per type), dependants without identity numbers | hcm.contacts.enabled, hcm.dependants.enabled |
| HCM-039, 040 | Work schedules (weekdays, alternate Saturdays) used by leave days, time evaluation and missing timesheets; compensatory time claims credited as a leave grant | hcm.schedule.enabled, hcm.compoff.enabled and hcm.compoff.* |
| HCM-061 | Background check record tied to a given consent | hcm.bgv.enabled |
| HCM-063, 065 | Configurable forms with typed answers and typed signature (no statutory form ships) | hcm.forms.enabled |
| HCM-088 | Incentive awards (target x achievement, optional cap) | hcm.incentives.enabled |
| HCM-098 | Benefit plans and enrolment (window, grade, dependants) | hcm.benefits.enabled |
| HCM-101 | Travel requests with daily limit and link to the expense claim by number | hcm.travel.enabled |
| HCM-111 | Employee directory (name, position, department, work email) | hcm.directory.enabled |
| HCM-115, 116 | Data subject request register with due date; consent records | hcm.dsar.enabled, hcm.consent.enabled |
| HCM-118 | Grievance cases, restricted to complainant, investigator and hcm.grievance.manage | hcm.grievance.enabled |

## Partly built
- HCM-011 country-specific data: the existing COUNTRY_FIELD kind already covers typed, confidential fields; nothing added.
- HCM-063 pre-boarding: forms and tasks exist; external candidate access without a login is not built.
- HCM-096 workforce planning: headcount only.

## Not built
- Approval only (A-1600 to A-1624): HCM-010, 012, 044, 049, 054, 055, 062, 066, 070, 080, 089, 099, 102, 103, 104, 105, 106, 117.
- Not built for lack of a decision or a platform piece: HCM-016 attachments (A-1615), HCM-025 read access log (A-1614), HCM-056 candidate CV and duplicate detection (A-1615), HCM-085 compa-ratio report (A-1623), HCM-059 offer letter e-acceptance, HCM-115 export and erasure actions (A-1605).
- Wave A2 rows HCM-001, 017, 041, 071, 100, 114 were not part of this task.

## Finished A1 items (tests only, plus one fix)
`HcmGapTestsTest`: HCM-046 project-manager timesheet approval (PS project manager read from the PS store; off, wrong person, no hours on the project, then approved), HCM-004 employee-change approval chain (applied only after approval), HCM-097 ad hoc CSV (formula neutralised, no sensitive columns), LeaveBalanceImporter and HolidayImporter scenarios, and resignation completion after the last working day (in `HcmB1Test.service`). The test found that the leave-balance importer did not check half-day steps at validation; fixed in `LeaveBalanceImporter`.

## Tests
- `HcmB1Test` 8 scenario tests (org, orgPeople, schedule, time, service, talent, privacy, rulesAndTrail): each first shows the feature refused while its switch is off.
- `HcmGapTestsTest` 5 tests. `PostgresHcmB1Test` runs 8 of the scenarios against real PostgreSQL (empty `hcm.record` before each).
- Full backend suite: 1294 passed, 0 failed (234 classes; baseline 1281 passed in 232 classes). flyway-all (hcm V3 applies), jdbc-typed (0 failed), pg-stores PostgresHcmB1Test pass.
- Frontend: vitest 320 passed (new `hcmB1Specs.test.js`), vite build, Playwright `hcmb1` 49 checks (15 report pages, 32 list pages, new-record form with switch off, navigation); `a1pages`, `a11y`, `hcm`, `hcm8`, `hcmclose`, `hcmtalent`, `hcmwave5` re-run green.

## Not run
No real Spring boot, no Maven (blocked), no EXPLAIN on volume. The OpenAPI file, generated client and role matrix are not regenerated (the integrator does that once); the new endpoints are under `/api/hcm/b1`. Role seeds: ESS and manager permission sets in `PermissionSync` gained the self-service and manager codes of the new kinds.
