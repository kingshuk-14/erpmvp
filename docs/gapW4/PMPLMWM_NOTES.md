# Wave W4 notes: Plant Maintenance, Product Lifecycle, Warehouse

Row numbers are data-line numbers of `docs/gap/PM_GAPS.csv`, `PLM_GAPS.csv` and `WM_GAPS.csv` (first data line = 1). Every new behaviour is behind a switch that defaults to off; with all off, results are identical to before (tests compare). No row posts to Finance; no finance event or adapter was added.

## Migrations
pm `V2__w4_pm.sql`, plm `V2__w4_plm.sql`, wm `V2__w4_wm.sql`: additive checks, unique indexes and lookup indexes on the jsonb document tables; no column drops. `db-tests/flyway-all.sh` passes (30 modules, 126 files). Postgres coverage: `standin/pg/harness/PostgresW4Test.java` (in `pg-stores.sh`).

## Permissions
New: pm.w4.report, print, whereused, search, settlerun, capacity; plm.w4.report, print, bomcopy, bommass; wm.w4.report, print, wm.binstock.import (importer, checked by MigrationService). Held back from the module roles in `PermissionSync.W4_HELD_BACK` (admin only): wm.binstock.import, plm.w4.bommass (A-2560, A-2580). `PermissionLintTest` lists wm.binstock.import as enforced in service; `Wave9RoleSeedTest` has a test for the held-back set. New document kinds use the standard kind permissions.

## Adapters
`wm.api.ImStockLookup` (read-only interface) is implemented by `mm.internal.service.MmImStockLookup` over Materials stock rows. No finance adapters. ModuleBoundaryTest passes.

## Rows built
PM: R01 equipment master, R02 install and dismantle history, R05 classification, R06 and R45 equipment BOM and where-used, R07 warranty, R08 and R09 measuring points and documents, R10 task lists, R11 work centres and planner groups, R12 catalogs, R13 equipment history, R14 importers, R17 and R24 calendar and shift factor, R22 capacity, R25 activity notification, R26 breakdown fields, R27 response times, postponement, escalation, R31 operations, R32 availability check and non-stock or text items, R35 confirmation per operation, R36 coding, R38 planned against actual cost, R39 printing, R46 key figures, R47 failure analysis, R56 planner-group scope, R58 due-job, R59 settlement run.
PLM: R2 usage, R3 alternatives, R4 item categories, R5 phantoms, R7 item validity, R8 operation assignment and backflush, R9 explosion, where-used, compare, R10 copy and mass replace, R15 routing times, R16 work-centre import, R17 inspection plan link, R27 document links, R28 document classification, R29 check-out, R31 document print, R42 BOM import, R43 authorisation by document class, R44 BOM, routing and change print.
WM: R1 warehouse numbers, R2 sections and indicators, R3 bin master, R5 load check, R6 and R34 doors, staging, loading, R7 importers including opening bin stock, R8 and R11 putaway rules, R13 LIFO and smallest-first removal, R18 pick differences, R20 and R21 transfer requirements, R27 ABC count, R28 count freeze, R30 reconciliation, R31 putaway and removal blocks, R41 bin labels, R51 authorisation by storage type, R52 print lists, R54 key figures, R55 monitor.

## Not built, and why
PM: R03 label mask, R20 multi-object plans, R29 mobile, R30 configurable order types (product direction); R33, R37, R51 and returns of unused parts (approval, A-2540); R34 permits (A-2544); R40 to R42, R52, R53 (external or out of scope).
PLM: R6 co-products (A-2582), R25 e-signature (A-2583), R30 CAD and R37 AI (A-2584), R38 to R40 recipes (A-2585), R35 graphical workbench, remaining rows structural or external.
WM: R14 wave from deliveries (A-501), R23 posting change, R26 physical-inventory posting (A-222, A-2562), R42 hardware (A-2570), R53 scheduled jobs, R38 returns, R4 and R10 handling units, R15 two-step picking, R22 two-step confirm, R48 quality inspection, R17 FEFO and batch bin stock (bin stock has no batch; structural).

## Integrator notes
- Tx fix: `ScanService.submit` is now `@Transactional` (outer, holds the session row lock); each scan event runs in a new transaction through `ScanEventTx` (REQUIRES_NEW, optional setter, null in plain tests). `tx-mandatory-check.sh` now reports rowlock 0, posting 0.
- Frontend: report and action pages in `frontend/src/modules/w4` (specs, actions, pages), registered in `a1/A1Reports.jsx`; PmApp, PlmApp, WmApp got NAV entries and routes. `w2/actions.jsx` accepts `lists: [field]` for comma-separated list fields. New document kinds use the shared `:kind` list pages. Print endpoints (PDF as base64) have no page; they are API only.
- Planning reads the lowest un-ranged alternative BOM (A-2581). DOC_DRAFT import creates bin and equipment headers only. Stuck tasks default to 24 hours.
- Modules marked MODULE_PARKED keep their parked state; nothing here changes that.

## Test evidence
Stand-in suite: passed=1700 failed=0 classes=324 (baseline 1672 and 321); PmW4Test 8, PlmW4Test 8, WmW4Test 11, Wave9RoleSeedTest +1. flyway-all, tx-mandatory-check, jdbc-typed, db-roles and PostgresW4Test pass. Frontend: vitest 380 passed (53 files), `vite build` ok, Playwright `w4pages` 31 passed.
