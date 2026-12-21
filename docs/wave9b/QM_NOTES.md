# QM wave 9b notes

Branch `wave9b-qm-module` (worktree w36, from main 4c516f5). The Chairman un-parked QM; this overrides spec rule 9 ("do not widen a parked module") for QM only.

## Migration versions used
- qm V2 (`db/migration/qm/V2__qm_wave9b.sql`), additive: three lookup indexes on `qm.record` (supplier+material, reference, ncr) and three CHECK constraints (status sets of the four new kinds, skip-log keys, claim keys and non-negative amount). qm V3 onward is free.

## What was built per row (stand-in evidence; no Maven Central, no real browser against production)
- QM-001 plans: sample type TABLE (SAMPLETABLE documents with lot-size bands, sample size, Ac/Re), dynamic modification (DYNMOD rules by supplier and material, levels NORMAL, TIGHTENED, REDUCED, SKIP, derived from the supplier score over a window), skip log (SKIPLOT). Gap: plans by material group, and no standard tables ship (A-921).
- QM-002 workflows: results sheet (one transaction per lot, all or nothing), defective units checked against Ac/Re, plain accept refused above the acceptance number, worklist (lots to inspect, to decide, actions, instruments, claims, reports), inspector page `/qm/results/:lot`. The chain plan, goods receipt, lot, results, decision, stock, NCR, CAPA, scorecard has an in-memory and a real-PostgreSQL scenario with stock and ledger agreement.
- QM-003 NCR and CAPA: optional auto NCR on reject (flag), supplier claim from the report (SUPCLAIM, records only, A-923), NCR ageing buckets.
- QM-004 certificates: PDF (CoC and MTC, REVOKED watermark, seal printed, "not an e-signature", A-925) and a download button.
- QM-005 SPC: named rule sets (SPC_RULESET) with configurable run, trend and alternation lengths, per parameter or global; a missing set refuses (A-922); the overview reports CONFIG_ERROR instead of failing.
- QM-006 calibration: unchanged except the dashboard and worklist now show overdue, due soon and locked-out counts. Manual lockout not built (A-929).
- QM-007 vision: unchanged seam; the page states the provider is a stand-in (A-926).
- QM-008 supplier scorecard: now also drives the dynamic-modification level; PPM chart on the dashboard.
- QM-009 audit export: unchanged; verified over the real audit store on PostgreSQL.
- QM-010 warranty: TF-IDF cosine clustering with a configurable stop-word list (provider id TFIDF, next to STUB), Pareto of failure modes and monthly claims and cost per currency (page `/qm/warranty-analysis`). No language model (A-927), no accrual (A-928).
- Dashboard `/qm/dashboard`: KPIs, rejection by material, monthly trend, supplier PPM, NCR ageing, SPC signals.

## Proposed status wording (nothing marked done here; the owner decides)
- QM-001, QM-002, QM-003, QM-005, QM-008: READY FOR UAT (stand-in evidence), with the gaps above stated.
- QM-004, QM-006, QM-009: unchanged wording; QM-004 adds the PDF.
- QM-007: PARTIAL (stub provider by design, A-30).
- QM-010: PARTIAL (statistical clustering; no language model, no accrual).

## New config keys (all in QmConfig, documented in the Admin Console)
- `qm.dynmod.enabled` false; `qm.dynmod.window_days` 365; `qm.decision.auto_ncr` false; `qm.spc.ruleset` empty; `qm.ncr.ageing_days` "7,30,60"; `qm.dashboard.trend_months` 6; `qm.nlp.stopwords` empty.
- New permissions: `qm.dashboard.read`, `qm.worklist.read`, `qm.sampletable.*`, `qm.dynmod.*`, `qm.skiplot.read`, `qm.supclaim.*` (including submit and settle), `qm.spcruleset` reference data. The QUALITY_USER role gets them through the module filter. `docs/role-permission-matrix.csv` was NOT regenerated (the exporter needs a live system and would also pick up PP's changes); regenerate it after the merge.

## Touch points outside QM
- `ParkedModules` and `application.yml` (`MODULE_PARKED:ewm,tm,pp,pm,plm,wm`): PP's edit to the same line will conflict; the result should drop both qm and pp.
- `Wp16HonestyTest`, `frontend/e2e/parked.e2e.mjs`: QM removed from the parked lists.
- MM: `QualityReceipt.inspect` and `ReceivingService` pass supplier and receipt to `InspectionApi.inspectionRequired` (default delegates to `hasPlan`, so MM behaves as before).
- `backend/db-tests/pg-stores.sh`: `PostgresQmTest` appended to the ALL list (merge hint: PP likely appends too).
- `docs/openapi/openapi.json` and `frontend/src/api/generated/client.js` were regenerated at the end; regenerate once more after merging.
- Test fixture: `QmExtEnv` extends ErpEnv; ErpEnv itself is untouched.

## Evidence
- Stand-in build: TOTAL passed=951 failed=0 classes=164 (940 before; +11 in QmWave9bTest). PermissionLintTest and ModuleBoundaryTest are in that run.
- Real PostgreSQL (`PostgresQmTest`): 12 steps PASS (V2 checks and indexes, table sample, goods receipt and stock/ledger agreement, results rollback, reject and block, NCR to claim to reversal, accepted receipt and scorecard, skip rule, SPC rule set, dashboard vs direct SQL, certificate PDF and audit export, clustering). jdbc-typed: 84 distinct statements, 0 failed. flyway-all: 26 modules, 47 files, all apply.
- Identical-ledger test `theNewSwitchesNeverChangeTheLedger`: flags off, flags on without rules, and a SKIP rule give the same ledger.
- Frontend: vite build ok; vitest 274 passed. Playwright (module suites only): qm9b 8, quality 16, parked 18, shell 19, a11y 50, all pass. The first attempt of qm9b in run-e2e.sh failed once and passed on the harness retry (it passes when run alone; suspected harness start timing on a shared machine, not investigated further).
- Demo data: `ops/demo/qm-demo-data.mjs` (fictional supplier, material, demo table, demo rule, plan) with `ops/demo/test-qm-demo.sh` (loads twice, repeatable). The plant must exist; the stand-in test uses plant 1010.

## Unverified
- Nothing ran against real Maven-built artefacts or a real browser against a deployed system; all is stand-in harness.
- `tx-mandatory-check.sh` reports one row-lock entry without a transaction opener, `WmOpsController.submit -> ScanService.submit > RecordStore.findForUpdate` (WM, not touched here; not compared with main).
- Visual design of the new pages was checked by the accessibility suite and a dashboard screenshot only, not reviewed by a designer.

## Not built / remains
- Manual instrument lockout (no SPI method), plans by material group, accrual posting, return-to-vendor movement and credit notes (A-923), real vision and language-model providers, e-signature on certificates.
