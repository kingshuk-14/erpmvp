# Wave B1: built, partly built, not built

Scope worked in order: PS, CO, FI; CRM and SD service-sales items plus the A1 open items; MM and SRC where capacity allowed. HCM and PLATFORM rows of wave B1 were outside this task and are not touched. Every feature is behind a switch that defaults to off, adds configuration, master data (reference kinds) and importers where data is involved, has a UI page or action where a user needs one, and has an in-memory test plus a PostgreSQL step for its migration. Approval rows are in APPROVALS.md (A-1400 to A-1417).

Migrations used: ps V8, co V6, fi V30 to V33, crm V3, sd V4. (mm: none needed.)

## Built

### PS
- PS-059 forecast to complete documents and report (one active forecast per project, database-enforced); PS-005 project dates and slip; PS-017 progress by measurement method; PS-025 (with CO-019, CO-049) allocation of activity and overhead to projects, reversible, no ledger posting; PS-036 and PS-057 closing cockpit, due list and the period-run job; PS-058 partners and notes; PS-041 billing plan approval switch.

### CO
- CO-015 activity types and activity prices (with analysis and proposals); CO-009 cost element groups; CO-063 report definitions and cost report with export; CO-065 budget holder view; CO-007 access by responsibility; CO-019 and CO-049 as above.

### FI
- FI-005 posting window per account type; FI-006 field status; FI-014 reconciliation accounts (subledger-only posting); FI-145 posting limits (fi V30).
- FI-027 reversal reason codes with date rule; FI-028 mass reversal with dry run and cap (fi V31).
- FI-029 change of a posted entry as a four-eyes document, ledger untouched (fi V32).
- FI-154 scheduled accrual job.
- FI-087 disputes, promises to pay, collection activities and the collector worklist (fi V33); FI-086 credit exposure is covered in SD (credit risk classes).
- FI-083 dunning notice PDF, FI-084 customer statement PDF, FI-151 journal voucher PDF, FI-152 income statement and balance sheet PDF (management information label), with e-mail of the first two.

### CRM
- CRM-016 sales processes and stage-required fields; CRM-017 service lines (one-time and recurring, discount, term) giving TCV and ACV; CRM-013 lead assignment rules; CRM-045 analytics; CRM-007 duplicate list; CRM-027 due and overdue tasks; CRM-023 quota attainment follows the owner (crm V3).
- A1 open item: quote PDF (crm.quote.pdf_enabled; button on the quote page).

### SD
- SD-040 margin approval (SdMarginTrigger, the A1 SPI now has an implementation); fails closed on unknown cost.
- SD-044 credit risk classes: cap, review cycle, oldest-open-invoice rule, credit-reviews-due report (sd V4); FI-086 exposure through the same.
- SD-080 sales reports: order backlog, billing list, sales by customer, material or month.
- A1 open items: order change adding lines (sd.order.amend_add_lines); open quotation and open order importers (loaded as drafts).

### MM
- A1 open item MM-034: price check on purchase-order change prices (mm.po.change_price_check).

### Roles
- PROJECT_MANAGER no longer holds ps.psactalloc.execute, ps.psperiodrun.execute and ps.forecast.activate; CONTROLLER does (A-1416).

## Partly built
- FI-152: the PDF exists, the statutory format does not (A-1408).
- CRM quote PDF (A1 open item): prints the quote as it is; there is no e-mail of the PDF from CRM yet (Sales output has e-mail).
- FI-086: the credit risk rules live in SD (sd V4); there is no separate FI screen.

## Not built (every other wave-B1 row of the modules in scope; none was started)
- FI (30): FI-003, FI-009, FI-011, FI-013, FI-018, FI-019, FI-020, FI-021, FI-022, FI-032, FI-035, FI-046, FI-049, FI-052, FI-060, FI-066, FI-072, FI-073, FI-080, FI-098, FI-100, FI-104, FI-112, FI-116, FI-118, FI-135, FI-136, FI-140, FI-157, FI-161
- CO (22): CO-011, CO-017, CO-018, CO-020, CO-024, CO-025, CO-028, CO-034, CO-039, CO-040, CO-041, CO-042, CO-052, CO-053, CO-057, CO-058, CO-059, CO-064, CO-066, CO-075, CO-079, CO-080
- PS (9): PS-006, PS-010, PS-011, PS-047, PS-048, PS-049, PS-050, PS-056, PS-061
- CRM (14): CRM-001, CRM-004, CRM-018, CRM-019, CRM-024, CRM-035, CRM-038, CRM-040, CRM-041, CRM-046, CRM-047, CRM-048, CRM-050, CRM-051
- SD (33): SD-001, SD-003, SD-006, SD-007, SD-008, SD-010, SD-011, SD-013, SD-017, SD-019, SD-020, SD-021, SD-022, SD-023, SD-027, SD-029, SD-032, SD-034, SD-035, SD-037, SD-038, SD-039, SD-041, SD-042, SD-048, SD-049, SD-050, SD-052, SD-055, SD-056, SD-079, SD-081, SD-082
- MM (42): MM-001, MM-002, MM-003, MM-004, MM-008, MM-009, MM-011, MM-012, MM-015, MM-016, MM-017, MM-018, MM-019, MM-021, MM-022, MM-023, MM-024, MM-027, MM-028, MM-029, MM-032, MM-033, MM-035, MM-036, MM-037, MM-038, MM-040, MM-041, MM-044, MM-047, MM-048, MM-053, MM-058, MM-060, MM-061, MM-068, MM-073, MM-081, MM-094, MM-097, MM-098, MM-100
- SRC (19): SRC-002, SRC-003, SRC-007, SRC-008, SRC-010, SRC-011, SRC-012, SRC-014, SRC-016, SRC-018, SRC-025, SRC-035, SRC-037, SRC-040, SRC-043, SRC-045, SRC-053, SRC-058, SRC-059
- HCM and PLATFORM rows of wave B1: outside this task, not touched.
- Of the FI rows, the ones that need a chartered accountant's rule first are listed in A-1417.

## Checks and known gaps
- Role permission matrix (docs/ROLE_PERMISSION_MATRIX.md) is not regenerated: the script needs a running system (ops/permission-matrix.mjs). Run it after deployment.
- Maven was not run (Central is blocked here); the stand-in harness, PostgreSQL steps and Playwright runs are the evidence.
- tx-mandatory-check reports one entry without a transaction opener, WmOpsController.submit; it is in warehouse code this wave did not touch.
