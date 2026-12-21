# Gap wave 4, PP and QM: notes for the integrator

Branch `gapW4-71` (from main a0022892). Row numbers are the data row numbers of `docs/gap/PP_GAPS.csv` (1-80) and `docs/gap/QM_GAPS.csv` (1-64). Approvals: `PPQM_APPROVALS.md` (A-2460..A-2478).

## Rows built (all behind default-off settings)
QM: 1, 2 (master characteristics, methods), 3 (catalogues), 4/5 (operation, work centre, method on plan lines; partial), 19 (batch and serial; manual and from a goods receipt line), 20 (per sample unit results with Ac/Re; partial), 23 (defects), 24 (decision codes, score, follow-up NCR), 25 (automatic decision), 31/32 (notification types, tasks), 40 (family plan), 45/46 (capability, history), 62 (CSV importers).
PP: 5/40 (capacity profile, shifts, planned downtime, queue and move time), 9 (production version), 10 (plant MRP data), 13 (importers for the new PP reference kinds), 18/19 (ND exclusion, MRP controller scope), 20 (lot size keys incl. minimum, maximum, fixed, rounding, splitting), 23 (in-house and delivery times), 26 (stock and requirements list), 45 (release availability check, materials only), 48 (delivery complete, under-delivery tolerance), 79 (schedule adherence; partial).

## Rows not built, and why
- Needs approval (blank decision in the CSV): PP 49, 54, 56, 60, 62; QM 7, 8, 14, 29, 34, 37, 57, 58, 64.
- PP 1-4, 6, 8: work centres, routings and BOM data belong to PLM (outside this part).
- PP 15 (net change), PP 31 (special procurement): need MM adapters; PP 33 (scheduled MRP): no system principal in the platform (A-2477). Remaining PP rows are shop floor, period end or manufacturing-only items of low pilot impact.
- QM not done: 6, 9, 10, 11, 12, 13, 15, 16, 22, 26, 27, 28, 30, 33, 35, 38, 39, 42, 43, 44, 50-53, 59-61, 63 (extra inspection origins, calculated and attribute characteristics, integrations and output items; low pilot impact or larger design).

## Migrations
- `db/migration/qm/V3__w4_defects_items_batch.sql` (indexes, status and key CHECKs; additive; rollback in header).
- `db/migration/pp/V3__w4_planning_data.sql` (indexes only).
- `db-tests/flyway-all.sh` passes with both (30 modules, 125 files).

## Permissions to seed into roles
New: `qm.defect.cancel`, `qm.ncritem.work`, `qm.analysis.read`, `qm.insplot.autodecide`, `pp.stockreq.read`, `pp.report.read`. The generated object permissions for the new DocTypes (`qm.defect.*`, `qm.ncritem.*`) and reference kinds (`qm.mastchar.*`, `qm.qmmethod.*`, `qm.qmcatalog.*`, `qm.qmfamily.*`, `qm.qmfamilyitem.*`, `pp.mrpdata.*`, `pp.wccapacity.*`, `pp.prodversion.*`) follow the usual pattern. PermissionLintTest passes.

## Settings (all default off)
QM: `qm.mastchar.enabled`, `qm.plan.group_enabled`, `qm.defect.enabled`, `qm.defect.block_accept`, `qm.decision.codes_enabled`, `qm.decision.auto_enabled`, `qm.lot.batch_enabled`, `qm.ncr.types_enabled`, `qm.ncr.items_enabled`, `qm.results.units_enabled`.
PP: `pp.mrp.plant_data_enabled`, `pp.capacity.profile_enabled`, `pp.release.check_mode` (OFF/WARN/BLOCK), `pp.receipt.delivery_complete_enabled`, `pp.receipt.underdelivery_bp` (0), `pp.prodversion.enabled`.

## Cross-module and adapters
- No finance posting is done by this part; no `fi` import.
- `plm.api.PlmApi` has two new default methods (`bomByNumber`, `routingByNumber`), implemented in `PlmService` (refactored `releasedBom/releasedRouting` into shared view helpers). Behaviour of the old methods is unchanged.
- QM keeps importing only platform; the batch from a goods receipt reads the receipt line field `qmLot` through the record store, not the MM API.
- MM's automatic inspection lot at goods receipt does not set the batch; use `/api/qm/w4/lots/{lot}/batch-from-receipt` or the lot action.
- The automatic decision is not wired into saving results (kept identical); it is `QualityService.autoDecide`, job `qm-auto-decision` (no-op while the flag is off) and `POST /api/qm/w4/lots/{lot}/auto-decide`. Both service methods that lock rows are `@Transactional`.
- The `NcrHook` has two constructors; the Spring one is marked `@Autowired`.
- New endpoints: `/api/qm/w4/...` (defects/pareto, characteristics/history, batches/{batch}, mastchar/{code}/where-used and /line, lots/{lot}/auto-decide, /batch, /batch-from-receipt, ncr/{ncr}/items-from-defects) and `/api/pp/w4/stock-requirements`, `/api/pp/w4/schedule-adherence`.

## Frontend
Specs in `frontend/src/modules/w4/ppqmSpecs.js` (registered in `A1Reports.jsx`), navigation and routes in `QmApp.jsx` and `PpApp.jsx`; defect and task lists use the generic document pages. No new styled tiles. Playwright was not run (it needs the running backend).

## Tests
Stand-in build before: 1672 passed, 0 failed (321 classes). After: 1686 passed, 0 failed (323 classes): `QmW4Test` 8, `PpW4Test` 6. tx-mandatory-check: posting 0; row lock 1 (pre-existing `WmOpsController.submit`). Vitest 377 passed (53 files); `vite build` ok. Not run: Postgres store and JDBC typed suites for the new kinds (the new kinds use the generic record store), Playwright.
