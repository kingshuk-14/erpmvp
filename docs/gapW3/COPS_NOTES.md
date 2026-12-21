# Wave 3 CO/PS large-design rows (branch gapW3-co-ps-large, from main 88c412e)

Status is kept current at each commit. See COPS_APPROVALS.md for approval rows A-2160.. and FI_POSTING_EVENTS_FOR_INTEGRATOR.sql for the posting events Finance must apply.

## Handoff: fi code is not edited by this branch
An attempted write into the fi directory (a fi migration V70 and `fi/api/AssetCapitalisation.java`) was blocked by the automatic safety check, because the instruction was "do not edit fi code". I did not retry it and did not reach the same effect another way. Instead:
- The asset-capitalisation port lives in `co.api.AssetCapitalisation` (fail-closed default); fixed assets can implement it from the fi side.
- The four posting events (PS_SETTLEMENT_GL, CO_SETTLEMENT_GL, IC_RECHARGE_PROVIDER, IC_RECHARGE_RECEIVER) are only in `docs/gapW3/FI_POSTING_EVENTS_FOR_INTEGRATOR.sql`. Until Finance applies them, G/L and intercompany postings are refused by PostingApi (intended fail-closed behaviour). Tests register them in the in-memory store.

## Built
- PS-034 settlement profile, rules (own, ancestor, project-wide), settlement document PSSETTLEMENT, receivers cost centre, order, segment (CO-PA), G/L (flag), asset (flag, fail closed), reversal, close check.
- CO-046 settlement to G/L, profitability segment and asset: via the PS-034 engine and `co.api.CoSettlementApi` (receiving side).
- CO-027 capex order capitalisation to AuC (fail closed via co.api.AssetCapitalisation) and order settlement to G/L: settlement-rule receivers ASSET and GL, flags `co.order.capitalise_to_auc` and `co.order.settle_to_ledger` (off), checked before any cost moves.
- CO-051 configurable CO-PA: concern, characteristics, value fields, derivation rules, transfer from costing facts or CO actuals, report with CSV, reversal.

- PS-030 billing corrections (credit invoice, refund advance, confirm credit), flag `ps.billing.corrections_enabled` (off), via Sales memo requests. Contract reduction is covered by the existing change order (variation stage). Customer advance and retention release already existed (BillingPlanService).
- CO-072 intercompany recharge: agreement CO_IC_AGREEMENT, document CO_IC_RECHARGE (post with approval, reverse), proposal report, flag `co.ic.recharge_enabled` (off); fails closed until Finance maps the two events.
- PS-062 cross-entity cost recharge: report of project labour by provider company and drafts of CO_IC_RECHARGE (`ps.recharge.cross_entity_enabled`, off).
- PS-031 (partly): project result in a second currency at document-date and report-date rates (`ps.fx.margin_enabled`, off). Not built: foreign-currency customer invoice and intercompany customer billing (need sd changes; A-2174).

- CO-021 and PS-024 overhead costing: rule kind CO_OVERHEAD_RULE (ORDER, COST_CENTRE, PROJECT, PRODUCT), run documents CO_OVERHEAD_RUN (orders, cost centres) and PS_OVERHEAD (projects, per leaf WBS element as project cost bookings), true-up to a date, multi-level through the sequence, reversible, Controlling only; `co.overhead.enabled` (off). Interest on funded project cost exists since wave W2 as a management report (ps-interest); it is not part of the overhead rules.
- CO-069 payroll cost to cost centres: port `co.api.PayrollCostSource` with the adapter `app.HcmPayrollCostSource` (reads a POSTED pay run), component map CO_PAYROLL_MAP, document CO_PAYROLL_COST, all or nothing; `co.payroll_cost.enabled` (off); refused while timesheet labour is costed unless `co.payroll_cost.allow_with_labour_cost`.
- CO-036 period-end WIP of internal orders: document CO_WIP_RUN, `co.wip.enabled`, `co.wip.order_types` (blank = none), ledger change behind `co.wip.ledger_enabled` and events CO_WIP_BUILD / CO_WIP_RELEASE (in the integrator SQL).
- CO-073 standard price change on stock: proposal report always; document CO_PRICE_CHANGE posts only through `co.api.InventoryRevaluation` (fail-closed placeholder ships; needs an MM/FI adapter), `co.price_change.enabled` (off).
- CO-035 (partly) cost components: estimate split with PRODUCT overhead rules, read only.
- CO-011 copy and mass change of hierarchies: `POST /api/co/w3/hierarchies/{n}/copy` and `/mass-change`.

## Not built, with the reason
- CO-032 transfer pricing and parallel profit-centre valuation (needs ledger valuation views: Finance; A-2181).
- CO-038 material ledger and actual costing (changes inventory valuation in Materials and the ledger; A-2179).
- CO-039 product cost collectors and repetitive or process manufacturing, CO-040 co-products and by-products, CO-041 sales-order and make-to-order costing, CO-042 service and subcontract cost component: manufacturing, low impact for the IT services pilot; no approval is blocking them.
- CO-035 costing variants, valuation variants, date control and the material price strategy (A-2180).
- PS-031 foreign-currency customer invoice and intercompany customer billing (sd changes, A-2174).
- CO-068, CO-043, PS-022: wait for the OPEN approval A-1310 (project cost carried in the ledger or not).

## Migrations
co V9 (w3_overhead_payroll_wip: shape checks of CO_OVERHEAD_RULE and CO_PAYROLL_MAP, one live transfer per pay run, one posted WIP run per company and date, lookup indexes), co V8 (w3_copa), ps V11 (w3_overhead: indexes), ps V10 (w3_settlement). All additive, with rollback statements in the file header. Checked: no other W3 branch adds a co or ps migration (w60 fi V36/V37, commercial mm/sd/src only), so co V8-V9 and ps V10-V11 are free for this branch.

## New permissions needing role seeding
Actions and reports: co.icrecharge.read, co.overhead.read, co.costcomponents.read, co.payrollcost.read, co.wip.read, co.pricechange.read, co.hierarchy.copy, co.hierarchy.masschange, co.copa.read, co.copa.transfer, ps.settlementreport.read, ps.overhead.read, ps.crossrecharge.read, ps.crossrecharge.draft, ps.fxmargin.read.
Document transitions: co.icrecharge.post and .reverse, co.overheadrun.post and .reverse, co.payrollcosttransfer.post and .reverse, co.wiprun.post and .reverse, co.pricechange.post and .reverse, co.copaline.reverse, ps.pssettlement.* (read, create, edit, post, reverse), ps.psoverhead.post and .reverse, ps.billplan.credit, ps.billplan.confirmcredit.
Document kinds (read, create, update by the usual pattern): co.co_overhead_run, co.co_payroll_cost, co.co_wip_run, co.co_price_change, co.co_ic_recharge, co.copa_line, ps.ps_overhead, ps.pssettlement. Reference kinds (read, update): co.overheadrule, co.payrollmap, co.icagreement, the PA_* kinds, ps settlement profile and rule.
Keep payroll transfer, WIP, overhead and price-change posting away from roles that can also maintain the rules (maker-checker is the approval chain on each post transition).

## Configuration keys (all default off or blank)
co.overhead.enabled, co.payroll_cost.enabled, co.payroll_cost.allow_with_labour_cost, co.wip.enabled, co.wip.ledger_enabled, co.wip.order_types, co.price_change.enabled, co.ic.recharge_enabled, co.pa.enabled, co.order.settle_to_ledger, co.order.capitalise_to_auc, ps.settlement.* (enabled, gl_enabled, asset_enabled, require_before_close, cost_element), ps.billing.corrections_enabled, ps.recharge.cross_entity_enabled, ps.fx.margin_enabled, ps.fx.rate_type.

## For the integrator
- Finance must apply `FI_POSTING_EVENTS_FOR_INTEGRATOR.sql` (now six more lines: CO_WIP_BUILD and CO_WIP_RELEASE) as an fi migration (next free number in the merged tree; w60 holds V36 and V37), then map the account keys. The file was applied to a scratch PostgreSQL in PostgresW3CoPsTest and is valid against the fi schema.
- Adapters still needed from other branches (all fail closed until then): `co.api.AssetCapitalisation` (fixed assets: AuC and asset settlement for CO-027, CO-046, PS-034), `co.api.InventoryRevaluation` (Materials and Finance: price-change posting for CO-073; the commercial branch has an mm revaluation migration that may be the base), `co.api.PayrollCostSource` is already adapted by `app.HcmPayrollCostSource` (reads a POSTED HCM pay run; none can exist until a payroll engine is installed).
- Frontend: `modules/w3/copsSpecs.js` and `modules/w3/copsActions.jsx` are new files; `a1/A1Reports.jsx`, `co/CoApp.jsx` and `ps/PsApp.jsx` get a few lines (the commercial branch adds `modules/w3/commercialSpecs.js`, `actions.jsx` and a line in A1Reports.jsx: expect a trivial textual conflict there).
- OpenAPI, the client and the role-permission matrix are not regenerated here (done once by the integrator).
- tx-mandatory-check reports one rowlock entry that is not from this branch: WmOpsController.submit -> ScanService.submit > RecordStore.findForUpdate (Warehouse, untouched here). Posting entries: 0.

## Verification (this branch, worktree w61, OUT=/tmp/avb-w3b, DB_SUFFIX=w3b)
standin/build.sh: 1560 passed, 0 failed (1549 before this continuation, which added Overhead 4, Payroll 3, WIP 2, PriceChange 1, HierarchyCopy 1; the W3 CO/PS tests in all: CoIc 2, CoOrderCap 3, CoPa 3, PsBillingCorrection 4, PsCrossRecharge 1, PsFxMargin 1, PsSettlement 8 and these 11). flyway-all: 30 modules, 114 files, PASS. pg-stores PostgresW3CoPsTest: 5 steps pass (the class is added to the default list). jdbc-typed: 42 statements, 0 failed. vitest 354 passed, vite build ok, Playwright w3copspages 25 pass, tiles 6, b2pages 42.

## Waiting on an OPEN approval (not built)
CO-068, CO-043 and PS-022 residuals (A-1310).

