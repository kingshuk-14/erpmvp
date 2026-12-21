# Wave W1 notes: CRM, Sales, Materials, Sourcing

Gap IDs below are those of `docs/gap/AlphaVyne_SAP_Gap_Register_and_Plan.xlsx`. Status: BUILT (usable and tested behind its switch), PARTLY (the stated part), NOT BUILT. Every switch defaults to off. Approvals raised: `COMMERCIAL_APPROVALS.md` (A-1750 onward).

## CRM (migration crm V5; committed in 4473fd4)
See the commit message and `CrmW1Test` (9 tests). Built: CRM-014 lead conversion creating the customer (A-1750), CRM-024 territories (A-1751), CRM-001 account classification, CRM-004 contact links, CRM-002 owner restriction (A-1753), CRM-035 installed assets, CRM-038 knowledge base and suggestions, CRM-040 NPS, CRM-048 automation (A-1752), quote PDF extras and e-mail (A-1754).

## SD (migration sd V6; `SdW1`, `SdW1Service`, `SdW1Jobs`, `SdW1Controller`, `SdW1Importers`; `SdW1Test`, 8 tests)
BUILT: SD-010 sales areas (reference kinds SALES_ORG, DIST_CHANNEL, DIVISION, SALES_OFFICE, SALES_AREA; field salesArea; checked against the customer sales data); SD-001 and SD-003 customer sales data (CUSTOMER_SALES: areas, payment terms, incoterm, price list, standard terms text, dunning procedure and tax classification as text); SD-017 sales document types (SALES_DOC_TYPE: validity days, customer PO, requested date, sales area required, default terms); SD-021 header, terms and line texts printed on the PDF; SD-022 incompletion rules (on save and at send or confirm) with a report; SD-081 authorisation by sales area and document type with separation of duties and a value limit (fail closed); SD-006 customer hierarchy in the credit check; SD-007 customer-material information and smallest quantity; SD-008 material sales data (smallest quantity, pricing group); SD-013 inquiries and the quotation made from one; SD-020 item-level rejection and billing or delivery block (line_block action); SD-034 graduated scales, SD-035 price lists and material pricing groups, SD-039 price per N units (all three rounded to the minor unit, A-1757), SD-037 exclusion and header discount; SD-079 margin report; SD-082 jobs (quotation expiry, billing due, credit review).
VERIFIED EARLIER (B1, tests in B1SdTest): SD-016 and SD-083 order change adding lines and the open order and quotation importers, SD-030 margin approval.
PARTLY: SD-055 (debit memo and cancellation types exist from B2; combined invoices and split criteria are NOT built, A-1760); SD-056 (blocks and reasons exist from B2; line-level added here); SD-020 (rejection is refused on a foreign-currency order, A-1759).
NOT BUILT: SD-019, 023, 027, 029, 041, 042, 048, 049, 050, 052 (goods-specific or needing a policy decision), SD-011, SD-032 (policy), SD-055 combined invoices.
Waiting on approval (not built): see A-1760 and the open rows A-1400 onward for the earlier waves.
Not built in the UI: the quotation-from-inquiry button (API `POST /api/sd/w1/inquiries/{n}/quote` exists).

## MM (migration mm V4; `MmW1`, `MmW1Service`, `MmW1Jobs`, `MmW1Importers`; `MmW1Test`, 5 tests)
BUILT: cost objects on requisition lines and goods order lines plus internal order (flag mm.w1.line_cost_objects, A-1762; the existing project commitment API counts them); MM-023 and MM-038 order types LIMIT and BLANKET with validity and value limit, enforced at order save and at invoice entry (A-1763); A-1520 printed order texts, incoterm, ship-to, vendor contact, line texts (A-1764); A-1521 overdue job company from the key mm.w1.overdue_company; MM-100 expiry alert and release reminder job (A-1767); MM-099 open requisition importer (drafts); MM-012 vendor tax data, MM-002 material types, MM-004 alternative units (stored; A-1766).
PARTLY: MM-012 (no validation, A-1766), MM-004 (not used for conversion), MM-099 (open GR/IR not loaded, A-1765).
NOT BUILT: MM-005 broader mass change, MM-008 plant data beyond MATPLANT, MM-022 number ranges (platform), MM-029 MRP requisitions, MM-036 schedule lines on the order (confirmation schedule exists from B2), MM-037 releases against a value contract beyond B2's cap, MM-058 batch, MM-019 one-time vendor, MM-097 notification topics beyond the two above.
WAITING ON APPROVAL (not built): MM-047, MM-048, MM-053, MM-060, MM-068 (new posting events and accounts, A-1507, A-1508), MM-081 evaluated receipt settlement (A-1506).
Note for the integrator: another branch added `mm/api/CostCentreCommitmentApi.java` and `mm/internal/service/CostCentreCommitments.java`; this branch did not touch them. They read open order lines by costObjectType COST_CENTER and costObject, which the line fields of this wave fill (goods lines included, when mm.w1.line_cost_objects is on).

## SRC (migration src V4; `SrcW1`, `SrcW1Service`, `SrcW1Controller`, ProcurementFacts.costLines; `SrcW1Test`, 5 tests)
BUILT: SRC-003 alternate lines and attributes on event lines (validated); SRC-007 technical-only bid view without prices (A-1768); SRC-011 award optimiser proposal (greedy, A-1768); SRC-025 supplier surveys with scores by criterion; SRC-002 sourcing task plan per event; SRC-037 rate-card consumption by role and hours (A-1770); SRC-040 spend by cost centre, project, order and internal order with drill-down (A-1770).
PARTLY: SRC-007 (the bid document stays hidden until the commercial opening; prices are hidden in the separate technical view), SRC-011 (a proposal, not an exact optimiser), SRC-025 (internal entry, nothing sent to the supplier), SRC-002 (no dependencies between tasks).
NOT BUILT: SRC-018 registration questionnaire gate (registration requirements from B2 still gate approval), SRC-059 guided request that creates a requisition (needs an mm API; ModuleBoundaryTest keeps src from importing mm), SRC-016 auctions (A-1515).

## Tests and checks
Full standin suite green (see the final report for counts). PostgreSQL: `PostgresWaveW1Test` (crm V5, sd V6, mm V4, src V4 steps; added to the ALL list of `db-tests/pg-stores.sh`). `db-tests/flyway-all.sh` applies all migrations in runner order. Vitest and `vite build` green. Playwright `frontend/e2e/w1pages.e2e.mjs` 24 passed. `tx-mandatory-check` reports no new entry (the one WM finding is older). `db-tests/jdbc-typed.sh` was not run (it needs a captured argument-types file).

## For the integrator
- Role seeding of the new permissions (iam/PermissionSync, platform territory): sd.auth.all, sd.incomplete.read, sd.margin.read, sd.salesarea.report, sd.hierarchy.read, sd.order.line_block, sd.inquiry.quote, sd.inquiry.close, mm.pr.import, src.rfq.technical_view, src.award.optimise, src.contractconsumption.read, src.costobjectspend.read, src.surveyscores.read, src.srctask.close, src.supsurvey.submit, and the CRM ones of the CRM commit. OpenAPI, the client and the role matrix were not regenerated.
- `MiniContext` (standin harness) now prefers the `@Autowired` constructor when a class has several of equal size.
- `PermissionLintTest.ENFORCED_IN_SERVICE_CODE` got one W1 line (crm.*, sd.auth.all, mm.pr.import).
- Test env: `CommercialW1Env` extends `B2Env` and registers the W1 services of CRM, Sales and Materials.
- Importer order numbers used: crm 1100-1112, sd 1120-1131, mm 1150-1154.

## Integration (2026-12-11)
- The commitment provider is `mm.api.CostCentreCommitmentApi` (impl `mm.internal.service.CostCentreCommitments`), adapted by `co.internal.service.MmCostCentreCommitments` for `co.api.CoCommitmentSource` (mm cannot import co). `ProjectCommitments` also counts approved requisition lines. Requisition lines count only while `mm.w1.line_cost_objects` is on. The cost object follows the requisition line into the order at conversion (`PurchasingFlows`, `MmB2Flows.convertApproved`). Tests: `MmCommitmentsW1Test`, `PostgresW1CommitmentsTest`.
- Role seeding of the permissions above is done in `PermissionSync` (see docs/STATUS.md); OpenAPI, client and role matrix were regenerated.
- Specs, spec test and page e2e of this branch were renamed to `commercialSpecs.js`, `w1CommercialSpecs.test.js`, `w1commercialpages.e2e.mjs` because the FI/CO/PS branch used the names `specs.js` and `w1pages.e2e.mjs`.
