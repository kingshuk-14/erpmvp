# AlphaVyne gap analysis against SAP S/4HANA: PP, QM, PM, PS, PLM, WM

Repo read: `/home/claude/work/alphavyne-erp` at main bd4eee8 (read only). Date of analysis: 2026-12-09. Rows: one per SAP capability, in `PP_GAPS.csv`, `QM_GAPS.csv`, `PM_GAPS.csv`, `PS_GAPS.csv`, `PLM_GAPS.csv`, `WM_GAPS.csv`.

## How to read this

- PRESENT means code exists and was read; it does NOT mean user-accepted. All evidence in the repo is stand-in harness evidence (no Maven, no deployed browser run; `docs/KNOWN_LIMITATIONS.md`, `docs/wave9b/PP_NOTES.md`, `QM_NOTES.md`). PARTIAL means a lighter model exists and the gap column says what is absent. MISSING rows carry `none found` unless a related object exists elsewhere.
- `customer_impact` is for a first discrete-manufacturing customer. Where the Indian IT-services company differs, the notes column starts with `SVC impact (Indian IT-services company): X.`; when that prefix is absent the two impacts are equal.
- `needs_approval` = YES for statutory content, external service, hard-to-reverse accounting behaviour, new dependency or personal data. Phases: Pilot = before a first customer of that type goes live; Phase 2 and 3 later. PM, PLM and WM are still on the parked list (`MODULE_PARKED=ewm,tm,pm,plm,wm`, `docs/KNOWN_LIMITATIONS.md`), so 'Pilot' for them presupposes un-parking.
- Evidence paths are repo-relative (`backend/src/main/java/com/alphaxine/alphavyne/...`). Endpoint evidence names the route in the module controller.
- SAP knowledge is from consultant-level knowledge. Web checks (concept names only; the search results returned old release help pages 4.6C, 4.70 and ERP 6.0, not S/4HANA 2023+ pages, and I did not fetch their content): results analysis methods https://help.sap.com/saphelp_46c/helpdata/EN/90/ba6f6b446711d189420000e829fbbd/content.htm ; inspection types https://help.sap.com/saphelp_46c/helpdata/en/be/00bbd8ca5311d2961800a0c930e04c/content.htm ; dynamic modification rule https://help.sap.com/saphelp_470/helpdata/en/3c/929d11db7d11d283cb0000e829fdb3/content.htm ; PM task lists https://help.sap.com/saphelp_46c/helpdata/en/c0/04c7e84ebb11d189110000e8322f96/content.htm ; PM catalogs https://answers.sap.com/t5/enterprise-resource-planning-blogs-by-members/catalogs-in-plant-maintenance/ba-p/13578749 . S/4HANA-specific items (MRP Live, DDMRP, Fiori app names) are not verified in this session. Transaction codes in `sap_reference` are from memory and should be spot-checked by a functional consultant before any customer-facing use.

## Counts per module and status

| Module | Rows | PRESENT | PARTIAL | MISSING | HIGH impact and not PRESENT | Needs approval (not PRESENT) |
|---|---|---|---|---|---|---|
| PP | 80 | 13 | 43 | 24 | 17 | 5 |
| QM | 64 | 10 | 36 | 18 | 17 | 9 |
| PM | 61 | 12 | 29 | 20 | 8 | 6 |
| PS | 62 | 18 | 31 | 13 | 17 | 12 |
| PLM | 45 | 12 | 18 | 15 | 4 | 5 |
| WM | 55 | 10 | 24 | 21 | 13 | 4 |
| Total | 367 | 75 | 181 | 111 | | |

## Counts per area and status

### PP

| Area | PRESENT | PARTIAL | MISSING |
|---|---|---|---|
| Master data | 1 | 6 | 6 |
| Planning | 2 | 12 | 9 |
| Scheduling and capacity | 2 | 2 | 1 |
| Production order | 3 | 12 | 3 |
| Period end | 0 | 4 | 0 |
| Shop floor | 4 | 1 | 3 |
| Integration | 1 | 2 | 2 |
| Authorisation | 0 | 2 | 0 |
| Output | 0 | 2 | 0 |

### QM

| Area | PRESENT | PARTIAL | MISSING |
|---|---|---|---|
| Master data | 0 | 6 | 4 |
| Configuration | 1 | 4 | 2 |
| Inspection processing | 2 | 6 | 5 |
| Notifications | 1 | 5 | 0 |
| Certificates and documents | 0 | 2 | 1 |
| Quality planning | 1 | 0 | 3 |
| Statistical quality | 0 | 3 | 0 |
| Calibration and equipment | 1 | 1 | 0 |
| Integration | 2 | 2 | 2 |
| Analytics | 2 | 2 | 0 |
| Authorisation | 0 | 2 | 0 |
| Period end and batch | 0 | 1 | 1 |
| Output | 0 | 2 | 0 |

### PM

| Area | PRESENT | PARTIAL | MISSING |
|---|---|---|---|
| Master data | 2 | 6 | 6 |
| Maintenance planning | 3 | 3 | 4 |
| Notifications | 1 | 4 | 0 |
| Orders | 0 | 9 | 4 |
| Spares | 1 | 2 | 0 |
| Cost and reporting | 2 | 0 | 2 |
| Compliance | 2 | 0 | 1 |
| Integration | 1 | 1 | 3 |
| Authorisation | 0 | 2 | 0 |
| Batch and period end | 0 | 2 | 0 |

### PS

| Area | PRESENT | PARTIAL | MISSING |
|---|---|---|---|
| Structures | 3 | 6 | 3 |
| Planning and budget | 2 | 6 | 1 |
| Costs and actuals | 3 | 2 | 2 |
| Revenue and billing | 1 | 4 | 2 |
| Period end | 1 | 2 | 3 |
| Change and control | 4 | 1 | 0 |
| Reporting | 2 | 3 | 0 |
| Integration | 0 | 5 | 1 |
| Authorisation | 1 | 1 | 0 |
| Output | 1 | 1 | 0 |
| Batch | 0 | 0 | 1 |

### PLM

| Area | PRESENT | PARTIAL | MISSING |
|---|---|---|---|
| BOM | 2 | 6 | 6 |
| Routing | 0 | 2 | 1 |
| Change management | 3 | 3 | 0 |
| Documents | 3 | 3 | 2 |
| Product data | 3 | 2 | 1 |
| Recipes | 0 | 0 | 3 |
| Process and integration | 1 | 0 | 1 |
| Authorisation | 0 | 1 | 0 |
| Output | 0 | 1 | 1 |

### WM

| Area | PRESENT | PARTIAL | MISSING |
|---|---|---|---|
| Structure | 0 | 4 | 3 |
| Putaway | 1 | 2 | 2 |
| Removal | 1 | 5 | 1 |
| Transfer | 0 | 2 | 2 |
| Replenishment | 2 | 0 | 0 |
| Inventory | 1 | 3 | 2 |
| Inbound/outbound | 3 | 3 | 1 |
| Scanning | 1 | 1 | 2 |
| Process control | 0 | 0 | 4 |
| Integration | 1 | 2 | 1 |
| Authorisation | 0 | 1 | 0 |
| Output | 0 | 0 | 1 |
| Batch | 0 | 0 | 1 |
| Analytics | 0 | 1 | 1 |

## Top 25 gaps for a first manufacturing customer

Ranked by what blocks or distorts a discrete-manufacturing go-live. Row names refer to `sap_capability` in the CSV of the module named first.

1. PP Production version plus PLM BOM alternatives (PP "Production version", PLM "Alternative BOMs"). One BOM and one routing per material, plant and date; no alternative by lot size or process. Effort M, no approval.
2. PP MRP data per material and plant (PP "MRP data per material and plant"). `MRP_PARAM` is keyed by material only, so two plants cannot differ; no MRP controller, MRP type, min/max lot, planning time fence. Effort M.
3. PP Lot-sizing procedures and lead-time determination. Only lot-for-lot with a rounding multiple; one lead-time number serves make and buy; MRP ignores routing times. Effort M.
4. PP Stock/requirements list. Planners get a run document, not a per-material time-phased view with pegging. Effort M.
5. PP Goods receipt reversal (102). Not built (PP_NOTES). Effort M, approval YES (valuation of finished goods and WIP).
6. PP Scrap posting and scrap account (A-902). Scrap is counted, never posted; cost sheet is an estimate. Effort M, approval YES.
7. PP Settlement rules and profiles. Fixed rule: clear to the variance account and CO; no receivers, no reversal. Effort M, approval YES.
8. PP Work centre master. Name, plant, cost centre, hours per day only; no activity types, formulas, efficiency, shifts. Effort M.
9. PP Capacity: shifts, parallel capacities and planned downtime that reduces capacity (also PM-PP link). Effort M.
10. PP Operation control key and component-to-operation assignment, so that backflush and issue can follow the routing. Effort M each.
11. Master data migration for BOM, routing, work centre, MRP parameters, inspection plans, equipment, bins (PP, PLM, QM, PM, WM rows). None of these has an importer; only materials, opening stock, finance and employees do. Effort M, Pilot.
12. QM Master inspection characteristics and catalogs/codes (defect, cause, usage decision). Each plan retypes limits; no coded defects. Effort M each.
13. QM Batch on the inspection lot and batch-level decisions (QM "Batch and serial reference"). Effort M.
14. QM Inspection types and lot triggers: delivery, stock transfer, customer return, recurring/shelf-life, operation-level in-process. Effort M.
15. QM Usage decision with codes, quality score and follow-up stock postings (scrap, return to vendor, partial lot). Effort M, approval YES for the postings.
16. QM Plans by material group and plan structure with operations. Effort M.
17. QM Defect recording against results with codes and classes. Effort M.
18. PM Task lists and order operations with work centre and planner group. A maintenance order has no operations, so planned work hours and trades cannot be planned. Effort L.
19. PM Catalogs (damage, cause, object part) so failure analysis by code works. Effort M.
20. PM Equipment BOM and spares structure. Effort M.
21. PM Scheduled order generation and order printing (job ticket, pick list). Effort S each.
22. WM Batch-level bin stock and FEFO removal (WM "Picking with batch/serial determination", "Stock removal strategies"). Bin stock is keyed by material and bin only. Effort L.
23. WM Handling units/pallets and labels (SSCC, bin, shipping). Effort L (HU), M (labels).
24. WM Physical inventory difference posting (A-222), WM-to-IM reconciliation report, and wave creation from deliveries (A-501). Effort M each, approval YES for the posting.
25. PP/PLM Co-products and by-products, subcontracting operations from the routing, and (if the customer is process industry) master recipes and process orders. Effort L, approval YES; treat as Phase 3 unless the customer profile demands it.

## Top 15 gaps for the Indian IT-services pilot

These come almost entirely from PS; PP, QM, PM, PLM and WM are LOW for a services company.

1. PS Results analysis and revenue recognition (POC, cost-based, WIP, reserves; Ind AS 115). `WipService` is read only and says revenue recognition is not built; Finance posts a template journal by hand. Effort L, approval YES (statutory, hard-to-reverse). Phase Pilot.
2. PS Time-and-material (resource-related) billing from approved timesheets at grade bill rates. Billing plan is milestone based only. Effort L, approval YES.
3. PS GST/tax determination on project invoices (HSN/SAC, place of supply, e-invoice, TDS). Tax is typed per invoice (A-32). Effort M, approval YES.
4. PS Authorisation by project, so consultants and project managers see only their projects. Effort M.
5. PS WBS element status management (release, TECO, lock, close one branch). Effort M.
6. PS Availability control with commitments (tolerances, warnings; POs and requisitions counted). `PurchaseCommitments` exists in MM but PS does not read it. Effort M.
7. PS Cost planning and forecast to complete by element and cost element, plus revenue plan. Effort L.
8. PS Budget supplements, returns, transfers and release. Today budget changes only through a change order. Effort M.
9. PS WBS attributes: billing element, responsible person, account assignment element; and a project profile with defaults. Effort M each.
10. PS General-ledger side of project cost (A-502, A-760). Cost sits in Controlling only; Finance reconciles by report. Effort L, approval YES.
11. PS Re-billable expense claims against WBS. No expense-claim document exists. Effort L, approval YES (personal data, tax).
12. PS Revenue schedule independent of billing (milestone, straight-line) and customer contract with rate card. Effort L, approval YES.
13. PS Foreign-currency and inter-company project billing for the USA entity. Effort L, approval YES.
14. PS Project close checks (open commitments, unbilled WIP) and a period-end closing cockpit with scheduled WIP/labour-booking jobs. Effort M.
15. PS Data migration of projects, WBS, budgets, billing plans, plus a project line-item report across projects (CJI3-style). Effort M each.

## Deliberate differences from SAP, with DECISIONS references

References are section headings in `docs/DECISIONS.md` (the file has no stable item ids); `A-nnn` are rows of `docs/APPROVALS_REQUIRED.md`.

- Generic record store, no module tables, one workflow engine: PP, QM, PM, PS, PLM and WM objects are JSONB documents with transitions as permissions ("2026-11-20 Order-to-cash, manufacturing, maintenance, projects, HCM core"; "Wave 2D/2E PLM+PP": everything stored in the generic JSONB record store). Consequence: no user status profiles, no custom fields.
- One released BOM and routing valid on a date; a release supersedes the previous version ("Wave 2D/2E PLM+PP"; backlog PLM-004). This is the root of the missing alternatives and production versions.
- Scheduling is finite forward/backward on a Monday to Friday plant calendar with holidays, "a planning simplification, not statutory logic" ("2026-11-25 PP scheduling"). MRP proposals are dated by one lead-time number ("2026-11-20 ... MRP: proposals carry the run date" was later extended with lead time).
- MRP is regenerative; advice-only exceptions, never auto-actions (A-904; `docs/wave9b/PP_NOTES.md`). Pegged make-to-order planning by document reference, not by special stock ("Wave 2D/2E PLM+PP").
- Costing: overhead is carried in the cost-centre activity price; standard-priced receipts credit WIP and settlement clears the remainder to the production variance account ("2026-11-20 ... Costing"). Moving-average issues; corrections by counter-movement only ("2026-11-19 Procure-to-pay").
- QI and blocked stock are two configured storage-location codes, not stock types ("2026-11-25 ... MM-009 quality stock").
- QM ships no standard, sample table or regulatory profile; tables and audit profiles are customer data (A-921, "2026-11-25 QM audit export", `docs/wave9b/QM_NOTES.md`). Certificate seal is SHA-256 integrity, not an e-signature (A-925, "2026-11-25 QM certificates"). SPC is X-bar/R with Nelson rules, statistics as doubles for display only ("2026-11-25 QM SPC"). Supplier claims record and do not post (A-923).
- PM: spares issue through MM at moving average and post; labour goes to Controlling only, no ledger ("2026-11-20 ..." and "Wave 4 close: operations", 2026-11-26). Plans fall due by calendar or meter. Statutory inspections are configuration only, no legal rule shipped (A-29, "Statutory inspections (PM-008)").
- PS: cost bookings go to Controlling on the project cost centre, not the ledger ("2026-11-20 ..." PS paragraph; A-502, A-760, A-824). Retention is not invoiced until released (A-32). WIP and unbilled revenue report is read only, Ind AS 115 not built (A-763, "2026-12-08 - WP-07"). Network schedule is computed on request, not stored ("Main: PS network/CO"). Scope additions via change order are unsupported ("PS change orders (PS-007)").
- WM: stock moves only through confirmed tasks; a count posts nothing (A-222); waves are not built from deliveries (A-501) ("2026-11-26 WM scanning, waves, cross-dock, visibility"; "Wave 5 operations close").
- PLM: click-to-sign document release is not a qualified e-signature (A-81); own canvas viewer, no third-party library (A-225); AI providers default-deny for egress (A-224) ("Shop-floor viewer and PLM AI hooks"). STEP/native CAD is not rendered (A-80).
- PP and QM were un-parked on 2026-12-08 and every new behaviour is behind a flag that is off (A-900..A-907, A-920..A-929; "2026-12-08 - Wave 9b integration"). PM, PLM and WM stay parked.

## Cross-cutting findings

- No importer exists for any master data of these six modules; migration is the most repeated Pilot gap (see rows tagged "Data migration").
- Scheduled jobs: only QM (CAPA reminder) and PM (spares reorder) register a `ScheduledJob`. PP MRP and alert scan, PS WIP and labour booking, WM replenishment and count-due are all manual or page-polled.
- Work centre and routing live in PLM and are consumed by PP through `PlmApi`; capacity data therefore sits one module away from the planner who uses it.
- Quality, maintenance and warehouse objects reference each other by free-text or SPI, with no shared batch dimension across MM, QM and WM; batch-level traceability is the structural limit for process and regulated industries.
- Every item marked PRESENT here still needs UAT; none is UAT-accepted. Backlog notes in `docs/backlog.csv` for PP and QM say READY FOR UAT (stand-in evidence), not DONE.
