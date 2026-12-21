# PP (production) - wave 9b notes

Branch `wave9b-pp-module`, worktree w35. Scope: backend `pp`, frontend `modules/pp`, `db/migration/pp`, tests, plus the minimum shared touch points. Nothing was pushed or merged. Backlog, STATUS, DECISIONS and APPROVALS_REQUIRED were not edited; decisions are in `docs/wave9b/PP_APPROVALS.md` (A-900..A-907).

## 1. What changed, per backlog row

Chain covered end to end: plan -> MRP -> convert -> release -> issue components -> confirm -> receive -> settle (and close, reversals, backflush when the flags are on).

| Row | Built in wave 9b | Still open (needs external service or customer decision) | Proposed status wording (not applied) |
|---|---|---|---|
| PP-001 MRP | Firming of planned orders (FIRMED, counted as supply, kept by later runs, convert from OPEN or FIRMED, convert-all); exception messages (cancel, bring forward, push out) with tolerance; started supply is never proposed for cancel | Exception need date is the earliest need only; no automatic action by design (A-904) | READY FOR UAT (stand-in evidence) |
| PP-002 strategies | Unchanged except that the chain test runs MTS through the whole flow | none new | keep as is |
| PP-003 capacity | Levelling suggestions (least urgent order gives way; spill of 10 workdays; running orders never moved) | Suggestions only, no auto-apply (A-907) | READY FOR UAT (stand-in evidence) |
| PP-004 shop floor | Scan terminal page (typed or scanned code `ORDER` or `ORDER/OP`), start/stop clock with measured minutes, step recording, component issue, defect report, work queue, open-alert banner; printable traveller with Code 128 B barcodes made by own code (no dependency); reversal of a confirmation and of a component issue; backflush; order CLOSED | Camera/RFID/machine/IoT stay stubs (A-82, A-505, A-506); offline tablet/PWA not built; shared-tablet identity (A-906) | READY FOR UAT (stand-in evidence) for keyboard-wedge/handheld scanners; real devices unverified |
| PP-006 vision | Nothing: no camera or vision provider (A-320 stays stub) | Provider | unchanged |
| PP-007 rework | Re-plan after a defect re-runs MRP only when `pp.rework.replan_mrp` is on and the actor holds `pp.mrp.run`; cost sheet with a labelled scrap-cost estimate | Scrap costing basis (A-902), auto re-plan decision (A-903) | READY FOR UAT (stand-in evidence) |
| PP-008 work instructions | Steps and linked model viewable at the terminal; traveller prints the steps | Offline tablet; no new document types | READY FOR UAT (stand-in evidence) |
| PP-009 alerts | Terminal shows the open alerts of the order; exceptions are MRP-side | Notification delivery stays a stub (A-30) | unchanged (delivery is external) |
| PP-010 OEE | KPI tiles, factor bar chart, utilisation, downtime Pareto, OEE trend by period (max 53 buckets), accessible table alternative | Machine data feed (A-82) | READY FOR UAT (stand-in evidence) |

Gaps known and not built: goods-receipt reversal; an issue reversal does not undo reservation consumption; no reversal in TECO; no scrap posting or scrap account (A-902); no automatic levelling; real tablet/offline mode; e-mail/SMS/push providers.

## 2. Configuration keys (all default off, none statutory)

`pp.terminal.enabled`, `pp.reversal.enabled`, `pp.backflush.enabled`, `pp.order.close_enabled`, `pp.mrp.exceptions_enabled`, `pp.mrp.exception_tolerance_days` (number, default 0), `pp.mrp.firming_enabled`, `pp.rework.replan_mrp`. Each carries its description and approval id in `PpModuleConfig.Keys`. With every flag off the behaviour and the ledger are identical to before; `PpWave9bTest` compares the ledger chain and balances of a flags-on and a flags-off run.

New permissions (auto-registered from the transitions): `pp.prodorder.reverse`, `pp.prodorder.close`, plus `pp.prodorder.read`. New transitions: planned order firm/unfirm; production order op_start, op_stop, op_clear_clock, reverse_confirm, reverse_issue, close. No new posting determination key: reversals use the posting API reversal, so the ledger needs no new account.

## 3. Database

Migration `db/migration/pp/V2__pp_status_checks.sql` (additive): CHECK constraints `record_status_planorder` (OPEN, FIRMED, CONVERTED, CANCELLED) and `record_status_prodorder` (CREATED, RELEASED, IN_PROGRESS, TECO, SETTLED, CLOSED, CANCELLED), conditional on kind so other kinds in the shared table are not affected. Rollback: the `ALTER TABLE ... DROP CONSTRAINT` lines in the file comment. No new column or index (new fields live in the jsonb `data`; the store queries a bound key so an expression index would not be used). Used version: pp V2 only.

## 4. Evidence (stand-in harness, no Maven)

- Full harness `build.sh`: 955 passed, 0 failed, 166 classes (baseline before this work 940 / 163), includes PermissionLintTest, ModuleBoundaryTest, WiringTest, SpringContractTest.
- New tests: PpWave9bTest (12), PpChainScenarioTest (2, in-memory chain with ledger balance and fictional demo data), HttpPpTerminalScenarioTest (1, 401/403/404/409/422 paths), PostgresPpTest (8 checks on real PostgreSQL 16: chain, statuses, the V2 CHECKs, reversals, terminal, exceptions, levelling).
- `tx-mandatory-check.sh`: posting sink 0 unguarded entries; rowlock 1 (WmOpsController.submit, WM, not PP, unchanged).
- `jdbc-typed.sh` 95 statements 0 failed; `flyway-all.sh` 26 modules / 47 files all apply.
- Frontend: vitest 29 files / 287 tests passed (new: barcode128 6, ppWave9b render tests); `vite build` OK.
- Playwright (single module suites, per instruction): pp9 7/7 (new), pp 6/6, parked 18/18, shell 19/19, a11y 56/56 (terminal, oee and capacity screens added to the sweep).
- Real-PG steps: see section 3 and PostgresPpTest; run with `AV_ARGTYPES=1 backend/db-tests/pg-stores.sh`.

## 5. Not verified

`mvn`/Spring context start/Jackson/Flyway on application boot (Maven Central blocked); the stand-in harness replaces them. No real barcode scanner, tablet, printer or browser other than the Playwright Chromium. The openapi file and client were regenerated with the repo script at the end (see git log).

## 6. Demo data

`ops/demo/pp-demo.mjs load` (fictional "Demo Pumps", every name marked "(fictional demo)"): two materials, released BOM, routing and work instruction, one released and scheduled order, one open order. Needs plant, company code, storage location and an active work centre in configuration. Run against the harness: works. Prints the traveller code to type at the terminal. Flags are not switched on by the loader.

## 7. Items for the integrator

- `ParkedModules.DEFAULTS` and `application.yml` (`MODULE_PARKED`) will conflict with QM's un-park: the result must exclude both `pp` and `qm`. Wp16HonestyTest and `frontend/e2e/parked.e2e.mjs` were adapted the same way.
- `docs/KNOWN_LIMITATIONS.md` still lists PP as parked; not edited here.
- Regenerate `docs/role-permission-matrix.csv` and `ROLE_PERMISSION_MATRIX.md` after the merge (new permissions above).
- Wave 8 spec rule 9 (do not widen a parked module) is superseded by the Chairman's un-park instruction.
- Likely textual conflicts: `backend/db-tests/pg-stores.sh` class list, `ErpEnv.java` (ledgerNet supplier, PlannedOrderHook registration), `a11y.e2e.mjs` route list.
- Merge A-900..A-907 into APPROVALS_REQUIRED.md.
