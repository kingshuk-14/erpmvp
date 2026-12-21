# Wave 2 FI/CO/PS notes (branch gapW2-fin-co-ps, from main b7971cb)

Migrations used: fi V35 (two posting events for payment differences; additive, no data). None in co or ps.
Tests: full suite 1434 passed, 0 failed, 270 classes (baseline 1402 / 262); vitest 341; Playwright w2pages 24 passed, 0 failed; flyway-all (30 modules, 103 files), db-tests run.sh 24, fi-v2.sh 71, platform.sh 63 green; pg-stores PostgresW2FinCoTest (new, 3 steps), PostgresW1FinCoTest, PostgresWaveB2FinTest, PostgresA1FinCoTest green; jdbc-typed 33 statements, 0 failed; tx-mandatory-check: posting 0, rowlock 1 (the known WmOpsController.submit). New test classes: PsW2Test 9, CoW2Test 3, CoSettlementW2Test 1, FiW2Test 6, FiBankW2Test 3, FiPaymentDifferenceW2Test 2, FiArW2Test 3.

## Built (switches default off, identical ledger when off)
PS
- Assignments and rates (PS_ASSIGNMENT, priced at cost rate and rate card), over-allocated report, `ps.assignment.enforce_capacity`, `ps.assignment.day_hours_milli`.
- Contract against billing plan (PSCONTRACT activation check `ps.contract.match_billing_plan`), SLA record PS_SLA on contracts.
- WBS documents (PS_WBS_DOCUMENT, `ps.documents.single_released`) and report.
- Network activity types, planned hours and cost by activity type (`ps.network.activity_type_required`), report.
- Project interest (PS_INTEREST_RATE) report.
CO
- Plan by quarter or week; plan and actual by cost-centre group (roll-up); standard hierarchy check (`co.hierarchy.standard`); planned allocation proposal (PERCENT/WEIGHT/FIXED, STAT_KEY refused) with optional save (`co.plan.allocation_enabled`, plan line field `credit` on ALLOCATION_ elements).
- CO-017 distribution cycles: already built earlier (method DISTRIBUTION/REPOSTING); no code needed.
FI
- FI-135 saved reports (FI_REPORT_DEF, run and CSV by account, month or ledger dimension); FI-009 income statement by function (FUNCTIONAL_AREA_MAP); FI-022 number-range gap check (report only); FI-020 mass change of accounts and copy of account assignment (preview always, apply behind `fi.account.mass_change_enabled`).
- FI-093 MT940 and CAMT.053 statement import (`fi.bank.structured_import`); FI-094 bank posting rules (BANK_POSTING_RULE, transition `post_rules`, `fi.bank.posting_rules_enabled`).
- UI pages for all report-type items (modules/w2/fincoSpecs.js), nav entries in PsApp, CoApp, Layout; importers PS_ASSIGNMENT, PS_SLA, PS_WBS_DOCUMENT, PS_INTEREST_RATE, FI_REPORT_DEF, FI_FUNCTIONAL_AREA_MAP.

- Slice 3 (after the coordinator's message): CO-026 settlement rules (`co.order.settlement_rules`, CO_SETTLEMENT_RULE, part settlement); FI-081 payment differences and bank charges (`apply_difference` on CUSTRECEIPT, migration fi V35); PS-048 PS_ORDER_LINK and `/api/ps/w2/order-backlog` (reads sd ORDER through RecordStores, no sd change); FI-116 FI_ASSET_COUNT and asset inventory report; FI-076 CUSTINVOICE (no tax, determination by category); FI-088 overdue interest computation and draft invoices; PS-026 re-billable flag on expense claim lines and report; FI-050 provision matrix FI_ECL_RATE, report and allowance true-up journal.

- Slice 4: FI-045 GR/IR clearing proposal and journal (SPI GrIrBalanceProvider + mm GrIrBalanceAdapter); PS-051 service entry sheet PS_SES with fail-closed ServiceEntryBooker; CO-001 CO_AREA with report; PS-047 material requirements with PS-006 component fields on network lines; FI-139 report packs; FI-118 group assets and low-value list. Postgres step added for FI-045 in PostgresW2FinCoTest.
- DEMO data note: account 551100 "Bank charges" and the determination rules of PAYMENT_DIFFERENCE_WRITEOFF, BANK_CHARGE_DEDUCTION and SALES_BILLING/INTEREST exist only in the demo chart seed (ChartOfAccounts and DeterminationService.DEFAULT_RULES, labelled DEMO, applied only when the rule table is empty); a customer maps its own accounts.

## Partly built
- FI-022 (gap check only; prefix/padding/external ranges wait on A-1900).
- CO-057 (proposal plus gated save).

## Not built (reason)
- FI-136 commitments by G/L (A-1911), PS-048 order-to-WBS link (A-1912), PS-026, PS-030, PS-051, PS-047 (cross-module wiring or open approvals such as A-1338), CO-047 (exists in PS as PS-013/14/15), CO-031 (covered by FI dimension P&L by segment).
- PS-030 credit for a reduced contract and GST on advances: A-32 is answered, but the tax treatment on the credit note is statutory and A-1380 (documents outside the engine) is OPEN; not built.
- FI-073 evaluated receipt settlement (MM invoicing change) and CO-039..042 (product cost collectors, co-products, order costing, subcontract costing; manufacturing and low impact for IT services): not built. CO-011 copy and mass change of hierarchies: not built (the group roll-up and the standard check are built).
- Other Wave B2 rows still not built (each is a large design: ledger and depreciation-area redesign, payment file formats per bank, leases, document splitting; not started for lack of budget, none is blocked by an open approval that I could confirm): FI-008, 016, 039, 041, 063, 089, 105, 106, 110, 111, 117, 163; CO-027, 035, 046, 051, 069; PS-024 overhead, 031, 062; low-impact CO-021, 032, 036, 038, 072, 073; FI-010, 040, 056 (A-1000), 090, 099, 101, 102, 113, 141, 142, 147, 153, 158, 159, 166.

## Waiting on approval or decision (not built)
FI-003, 018, 021, 049, 060, 072, 100, 104, 112 (chartered accountant); FI-035; FI-115; FI-055 (A-1000 cash discount); FI-082 (A-1001 dunning fees); FI-002 (A-1002 account length); CO-070 (A-1003 depreciation to CO); FI-098 (A-1422); FI-046 (A-1420); A-1436; asset opening A-810/A-13; every A2 row citing an open A-13xx; statutory or tax rows (FI-107, 129, 134, 165, 167, 070, 126); GST returns, e-invoice, e-way bill (Phase 2).

## New permissions needing role seeding
ps.assignmentreport.read, ps.contractlink.read, ps.wbsdocuments.read, ps.networkcost.read, ps.projectinterest.read; auto from reference kinds: ps.assignment / ps.sla / ps.wbsdocument / ps.interestrate (.read/.update); co.planperiods.read, co.grouprollup.read, co.planallocation.run, ps.orderbacklog.read, ps.rebillable.read; fi.overdueinterest.read, fi.overdueinterest.invoice, fi.ecl.read, fi.ecl.post, fi.assetinventory.read, fi.grirproposal.read, fi.grirproposal.post, fi.assetgroups.read, co.areas.read, ps.materialreqs.read, ps.pses.submit, ps.pses.approve, ps.pses.book; fi.reportwriter.run, fi.functionalstatement.read, fi.account.massupdate, fi.numberranges.read; auto: fi.reportdef, fi.functionalarea, fi.bankpostingrule (.read/.update); document transition permissions fi.bankstmt.postrules, fi.custinvoice.post, fi.custinvoice.update (auto from the document type), auto ref permissions for CO_SETTLEMENT_RULE, PS_ORDER_LINK, FI_INCOME_CATEGORY, FI_ASSET_COUNT, FI_ECL_RATE, BANK_POSTING_RULE. Not regenerated: openapi, client, role matrix (integrator).
