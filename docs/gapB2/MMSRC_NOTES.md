# Wave B2: Materials (MM) and Sourcing (SRC), built, partly built, not built

Scope: the 42 MM and 19 SRC rows of wave B1 of the SAP gap analysis, in the order set for an IT-services company: procurement of services and subcontractors, service entry and acceptance, vendor evaluation, requisition and approval, contracts and outline agreements, RFQ and sourcing events, three-way match, reporting; then the goods side. Every feature is behind a switch that defaults to off, additive migrations only, integer minor units, no statutory constants in code. FI, CO, PS, CRM and SD were not touched.

Migrations used: mm V3 (CHECK constraints for source list, tolerance key, authorisation limit, release rule; indexes), src V3 (indexes, unique one live scoring per evaluator, CHECK constraints for attestation, scoring, corrective action, split award, services catalogue, registration requirement). No column changes: the fields live in the jsonb of the record tables.

Tests: full standin suite 1256 passed, 0 failed, 227 classes (baseline before the wave 1230 / 222). New classes: MmB2MasterTest (3), MmB2DocsTest (7), MmB2ReportsTest (3), B2ServiceEntryTest (1), SrcB2Test (12). PostgreSQL: PostgresWaveB2Test (5 scenarios on real PostgreSQL), flyway-all (86 files apply in runner order), tx-mandatory-check (no entry from this wave; one pre-existing WM finding). Frontend: vitest 318 passed (3 new), vite build, Playwright b2pages 22 passed, tiles 6, a1pages 19, b1pages 22 passed.

## Switches (all default off)
mm.b2.purch_group_required, vendor_data_enforced, source_list_enforce, release_rules, auth_limits, pricecond_min_qty, tolerance_keys, delivery_completion, invoicing_plan, price_adjustments, po_texts, service_entry, overdue_grace_days (number, 0); src.b2.sealed_bids, opening_quorum (2), tco_comparison, cost_of_capital_bp (0), team_scoring, bafo, attestation_required, registration_requirements, contract_controls.

## MM
Built
- MM-003 material group (MATGROUP); MM-009 purchasing view of a material (MATPURCH: purchasing group, order unit, over- and under-delivery tolerance); MM-021 purchasing organisation and group (PURCH_ORG, PURCH_GROUP; group on PR and PO, required behind a switch).
- MM-012 vendor contacts and addresses (VENDOR_CONTACT, several per vendor); MM-015 and MM-018 vendor purchasing data: purchasing block, minimum order value, incoterm, tolerance group; MM-016 price condition: vendor material number, minimum quantity, order unit, planned delivery days; MM-040 discount, surcharge and freight on the expected price.
- MM-017 source list with fixed, allowed and blocked sources and quota; MM-028 source determination (fixed, then quota or priority, then cheapest price condition) and collective conversion of approved requisitions into draft orders grouped by vendor and plant.
- MM-027, MM-032, MM-094 release rules (named approvers by criteria) and authorisation limits per person, fail closed; layered over the platform chains.
- MM-035 order texts (header, line, standard terms per vendor) and MM-041 incoterm, place, ship-to and vendor contact on the order.
- MM-044 under- and over-delivery tolerance, delivery completed indicator that closes a line; MM-073 tolerance keys with soft (warning) and hard (block) limits per tolerance group; MM-081 invoicing plan (an invoice cannot exceed what the plan released).
- MM-024 service entry sheet (SES: submit, second-person accept, reject; a service line is received only up to the accepted quantity); MM-036 order confirmation with a schedule and confirmed date on the line.
- MM-037 contract value cap enforced on orders (fed by the SRC contract cap); MM-061 stock on a key date rebuilt from the material documents; MM-098 open order lines, overdue list, order history with receipts and invoices, spend by vendor, material, group, purchasing group or month; MM-011 change history of an object from the audit trail; MM-019 duplicate vendor report.
- CSV importers for the ten master data kinds (MM_MATGROUP and so on). SRC-045 receipt draft from a supplier shipping notice (read only).

Partly built
- MM-012 no PAN/GSTIN split or MSME flag on the vendor master (platform master data not changed). MM-019 duplicate report only; no one-time vendor concept, no external tax-portal check. MM-024 only the service-entry part of item categories; no consignment, third-party or limit items. MM-036 schedule lines per line via confirmation; no schedule line on the order itself. MM-037 value cap only; no release documents against a value contract. MM-081 plans only; no evaluated receipt settlement (A-1506). MM-027, MM-032 criteria as an authority check, not in the chain selection (A-1501). MM-097 the platform notification rules fire on `mm.po.delivery_overdue`; approval request e-mails are the platform's (wave A1). MM-100 overdue-delivery job (mm-overdue) built; no expiry-alert or release-reminder job.
- MM-033 covered by the platform (approval delegation, escalation and reminders of wave A1); nothing built in MM.

Not built (remaining)
- MM-001 material master basic data fields (platform master data), MM-002 material types as configuration, MM-004 alternative units of measure with conversion, MM-008 plant data: safety stock, MRP type, lot size, MM-022 number ranges per company and fiscal year, MM-023 PO types (framework, limit, blanket), MM-029 requisitions from MRP, MM-038 limit orders, MM-047 receipt without order, MM-048 stock types, MM-053 movement types and reason codes, MM-058 batch master with characteristics, MM-060 special stock, MM-068 split valuation. The unbuilt posting-related rows need new FI posting events and account decisions (A-1507, A-1508).

## SRC
Built
- SRC-002 copy event and template flag (suppliers are not copied); SRC-003 service and free-text event lines (description, line type, target price, lot) that carry into the contract as rate-card or service lines; SRC-007 sealed bids with a controlled opening by two different people and a commercial opening gate, bids hidden from other buyers until opened; SRC-008 event questions and answers with broadcast to all invited suppliers (portal endpoints); SRC-010 total cost of ownership in the comparison; SRC-011 split award (one contract per supplier with the share of the quantity); SRC-012 evaluation team with weights, conflict declaration that excludes the evaluator; SRC-014 best and final offer rounds in the same event (latest round counts).
- SRC-025 supplier corrective actions (plan, verify by another person, close); SRC-035 contract hierarchy (master and child within validity), amendments with version history; SRC-037 value cap and rate-card lines; SRC-043 sourcing dashboard (status, cycle time, participation, savings per buyer); SRC-053 attestations (NDA, conflict of interest, code of conduct) checked at opening, scoring and supplier bid; SRC-058 importers for supplier profiles, supplier documents and contracts (as drafts) plus registration requirements and the services catalogue.

Partly built
- SRC-007 two envelopes: the technical opening and the technical scores gate the commercial opening and the comparison, but bid prices are hidden only until the commercial opening, not during technical scoring (technical scoring runs through the questionnaire responses). SRC-018 registration requirements gate approval on required documents; the registration questionnaire is informational. SRC-040 spend includes posted non-PO invoices (net of the lines); no classification engine and no cost-centre drill-down. SRC-059 services catalogue with rate and approval policy; no guided request that creates a requisition. SRC-002 no sourcing project workspace or task plan. SRC-003 no alternates or per-line attributes. SRC-011 manual scenario only, no optimiser.

Not built
- SRC-016 forward, Dutch and Japanese auctions and weighted auctions.

## Extra (not a B1 row)
Service entry sheet (SES), order confirmation (POCONF) and invoicing plan (INVPLAN) are new document kinds; the service entry sheet is the acceptance gate under MM-024 and MM-036. The register rows for MM-050 and MM-046 (wave B2 rows) were not worked.

## Files likely to conflict with another branch
backend/src/test/java/com/alphaxine/alphavyne/erp/ErpEnv.java, platform/iam/internal/PermissionSync.java (four held-back permissions), db-tests/pg-stores.sh (ALL list), PermissionLintTest.java (importer permissions), frontend modules/a1/A1Reports.jsx (one import and one assign line, and the `:name` path segment in `resolve`), modules/mm/MmApp.jsx and modules/src/SrcApp.jsx.
