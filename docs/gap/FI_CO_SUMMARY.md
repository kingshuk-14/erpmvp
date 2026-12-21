# FI and CO gap analysis against SAP S/4HANA (AlphaVyne main bd4eee8)

Scope: AlphaVyne modules FI (Finance) and CO (Controlling) compared with SAP S/4HANA at the level a functional consultant would check. Pilot customer assumed: an Indian IT-services company (projects, sales, procurement, HR without payroll). Rows are in `FI_GAPS.csv` (167 rows) and `CO_GAPS.csv` (80 rows). The repository was only read; nothing in it was changed.

Method and limits. AlphaVyne facts come from reading the code, migrations, config keys, `docs/openapi/openapi.json`, `docs/backlog.csv`, `docs/DECISIONS.md` and `docs/APPROVALS_REQUIRED.md`. SAP capabilities come mainly from consultant knowledge. Three SAP pages were fetched or searched and are cited in the notes column: SAP Learning on the settlement profile and on asset parallel valuation (both fetched), and the SAP Document and Reporting Compliance product page (search hit only). Statements that rely on SAP search-hit titles without a fetched page say so in the notes. Nothing in the repository was run: all AlphaVyne evidence is from reading code, and the project itself records that Maven, Spring boot and Flyway-on-boot have never run (`docs/KNOWN_LIMITATIONS.md`). Where a behaviour was inferred from names or a grep rather than read in full, the row says "not verified".

## 1. Counts by status and area

### FI (167 rows: 33 PRESENT, 59 PARTIAL, 75 MISSING)

| Area | PRESENT | PARTIAL | MISSING | Total |
|---|---:|---:|---:|---:|
| Enterprise structure | 1 | 4 | 6 | 11 |
| GL master data | 0 | 5 | 4 | 9 |
| Journals and documents | 4 | 5 | 6 | 15 |
| Account determination | 3 | 0 | 0 | 3 |
| Ledgers | 0 | 2 | 1 | 3 |
| Period-end close | 4 | 4 | 3 | 11 |
| Accounts payable | 3 | 4 | 14 | 21 |
| Accounts receivable | 4 | 8 | 6 | 18 |
| Bank and cash | 1 | 4 | 6 | 11 |
| Fixed assets | 2 | 8 | 6 | 16 |
| Tax | 0 | 4 | 8 | 12 |
| Reporting | 4 | 3 | 3 | 10 |
| Consolidation | 0 | 1 | 1 | 2 |
| Controls and compliance | 4 | 2 | 1 | 7 |
| Output and forms | 0 | 2 | 2 | 4 |
| Batch and jobs | 0 | 0 | 1 | 1 |
| Migration | 2 | 0 | 2 | 4 |
| Integration | 1 | 3 | 1 | 5 |
| India specifics | 0 | 0 | 4 | 4 |
| **FI total** | **33** | **59** | **75** | **167** |

Not-PRESENT rows rated HIGH for the pilot: 35. Not-PRESENT rows that need an approval: 78. Not-PRESENT rows suggested for the Pilot phase: 44.

### CO (80 rows: 12 PRESENT, 29 PARTIAL, 39 MISSING)

| Area | PRESENT | PARTIAL | MISSING | Total |
|---|---:|---:|---:|---:|
| Organisation and integration | 0 | 2 | 5 | 7 |
| Cost elements | 0 | 0 | 2 | 2 |
| Cost centres | 0 | 4 | 2 | 6 |
| Allocations | 0 | 4 | 3 | 7 |
| Internal orders | 0 | 4 | 2 | 6 |
| Profit centres and segments | 0 | 1 | 3 | 4 |
| Product costing | 2 | 4 | 4 | 10 |
| Project and service costing | 1 | 3 | 3 | 7 |
| Profitability analysis | 0 | 1 | 4 | 5 |
| Planning and budgeting | 2 | 1 | 3 | 6 |
| Reporting and analytics | 2 | 1 | 3 | 6 |
| Integration | 2 | 2 | 3 | 7 |
| Controls and audit | 2 | 1 | 0 | 3 |
| Data and migration | 1 | 1 | 0 | 2 |
| Output and forms | 0 | 0 | 1 | 1 |
| Batch and jobs | 0 | 0 | 1 | 1 |
| **CO total** | **12** | **29** | **39** | **80** |

Not-PRESENT rows rated HIGH for the pilot: 11. Not-PRESENT rows that need an approval: 23. Not-PRESENT rows suggested for the Pilot phase: 27.

## 2. Root cause behind most CO gaps

The journal line (`fi.journal_line`) carries account, amounts, currencies, rate and business partner only. It has no cost centre, profit centre, segment, project or internal order (`docs/APPROVALS_REQUIRED.md` A-824 says so in terms). Controlling is therefore a separate record store (`co.record`) fed by explicit calls to `CostingApi.record` from MM (issue to cost centre, service-PO receipt), PP, PM and PS. Everything that reaches the ledger without one of those paths (manual journals, depreciation, bank charges, any future non-PO vendor invoice) never reaches CO, and no reconciliation exists between the two. Adding the dimension to the journal line is a hash-version and trigger change, so it needs an explicit decision before more CO features are built on the current shape.

## 3. Top 25 gaps for the pilot customer (Indian IT-services company)

Ordered by what blocks day-to-day accounting or statutory compliance first. "FI:" or "CO:" names the CSV; the capability text is the row label.

1. FI: Segment / profit centre / cost centre / project as a posting dimension on every journal line. Without it, practice and project P&L cannot come from the ledger.
2. CO: Real-time FI to CO integration, plus the FI-CO reconciliation report. Today CO actuals and the ledger can drift silently.
3. FI: Vendor invoice without purchase order (rent, SaaS, professional fees) with GST, TDS and cost object. The vendor invoice document requires a PO and manual journals on AP accounts are refused; the only route is a service PO behind `mm.service_accrual_enabled` (default off).
4. FI: Vendor credit memo / debit memo. Cancel reverses the whole invoice.
5. FI: GST tax determination (place of supply, CGST/SGST/IGST split, multiple GSTINs, HSN/SAC master, reverse charge). The engine is a skeleton, off by default, with no rules shipped (A-03, A-17 deferred; A-700).
6. FI: E-invoice (IRN, QR) via GSP. Stub only; the repository itself notes e-invoicing is mandatory above Rs 5 crore turnover. A-17 states the Phase 2 clock is already running.
7. FI: GST returns and 2B reconciliation. Nothing is prepared; inbound documents are keyed in by hand (A-701, A-702).
8. FI: Foreign-currency vendor payments with realised FX. Foreign-currency vendors are skipped in the payment run (A-16, hold for CA).
9. FI: Foreign-currency valuation of G/L balances (bank, deposits, advances). Revaluation covers open AP and AR items only.
10. CO: Currency handling. Margin for a USD-billed, INR-costed project cannot be netted into one figure (A-201: no FX in CO).
11. FI: Export-of-services support: LUT register, FIRC/e-FIRA matching, realisation tracking, bank charges on foreign receipts (payment-difference tolerance and write-off).
12. FI: Revenue recognition under Ind AS 115 and posting of unbilled revenue / WIP. The report and journal template exist but nothing posts (A-402, A-763).
13. FI: Vendor bank master with change control, and a bank payment file (NEFT/RTGS). Neither exists (A-14 puts the file in Phase 2).
14. FI: Payment terms master per vendor and customer, with the MSME 45-day control and Sec 43B(h) report. Only one global number of days exists.
15. FI: Special period or controlled post-close window for statutory-audit adjustments. Year-end close is permanent and reopen is refused (A-05), which conflicts with normal audit practice.
16. FI: Bank statement posting rules for charges and interest. Reconciliation never posts (A-409), so each monthly close needs manual journals.
17. FI: Open-item clearing on G/L accounts (GR/IR, bank clearing, TDS payable, suspense). Clearing exists for AP and AR only.
18. CO: Profit centre accounting with revenue (practice or delivery-unit P&L). The report is cost-only.
19. CO: Utilisation, bench cost and billable-versus-non-billable analysis. Listed as a known limitation.
20. CO: Project costing as a CO object (WBS) with settlement and results analysis. Project cost goes to a project cost centre; no settlement; the ledger tie is by source document only.
21. CO: Cost element master linked to G/L accounts. Cost element is free text on every actual.
22. FI: Asset acquisition from PO or invoice, and a Schedule III fixed-asset movement schedule. Capitalisation is a separate manual document through a clearing account; no movement schedule.
23. FI: TDS timing at invoice booking, returns data (26Q), Form 16A, and 26AS-based receivable follow-up. Deduction happens only at payment (A-725, CA to confirm); returns stay outside.
24. FI: Attachments (scanned invoice, approval evidence) on FI documents for audit.
25. FI: Employee expense claims / reimbursements, since AP reconciliation accounts cannot be journalled and payroll is out of scope.

Also worth scheduling soon (rows exist in the CSVs): G/L account change and block actions (create-only today), CO period lock aligned to FI periods, expected credit loss provision, and a controlled approach to Ind AS 116 leases.

## 4. Top 25 gaps for a general customer (manufacturing or trading)

1. FI: Dimension on journal lines plus document splitting (profit centre / segment balance sheet).
2. CO: FI-CO real-time integration and reconciliation; cost element master tied to G/L.
3. CO: Overhead costing (costing sheets, overhead rates) and cost component structure for product costing. Overhead is deliberately folded into the activity price today.
4. CO: Period-end WIP calculation and variance settlement postings (A-402).
5. CO: Material ledger / actual costing with revaluation postings and multi-level price determination (report-only today).
6. CO: Co-products and by-products, product cost collectors and repetitive manufacturing.
7. FI: GR/IR clearing (MR11 equivalent); today only a read-only aged report.
8. FI: Vendor invoice without PO, vendor credit memo, and the payment file.
9. FI: GST engine, e-invoice and e-way bill. E-way bill is a stub; goods movement needs it from day one.
10. FI: GST returns, TCS (Sec 206C(1H)) and 194Q-type thresholds (A-723).
11. FI: Cash discount and payment terms master (A-406 rejected for the pilot, relevant for trading).
12. FI: Cheque management and petty cash / cash journal.
13. FI: Asset acquisition from PO, assets under construction, asset transfers, partial retirement, Schedule II component accounting.
14. CO: Internal order settlement profile with multiple receivers, G/L and asset receivers, and capitalisation (A-200).
15. CO: Configurable CO-PA (characteristics, value fields, derivation) and reconciliation of PA to the ledger.
16. CO: Commitment management and availability control by percentage thresholds.
17. CO: Statistical key figures, indirect and direct activity allocation, activity-type price calculation.
18. FI: Open-item management on G/L accounts and regrouping of receivables and payables (F101 equivalent).
19. FI: Financial statement version maintenance, statutory layouts, equity statement and notes (A-304).
20. FI: Intercompany: cross-company postings with clearing accounts, revenue/expense and stock-profit elimination, currency translation.
21. CO: Standard cost release does not document an inventory price-change posting (not verified beyond the release path).
22. FI: Extended foreign-currency handling: G/L account currency, bank accounts in foreign currency with revaluation.
23. FI: Authorisation by account range, document type and amount limit.
24. FI: Scheduled background runs (depreciation, reversal, dunning, revaluation) and a self-service report builder.
25. FI: Dunning output, dispute management and collections worklist.

## 5. SAP concepts AlphaVyne deliberately does differently

| SAP concept | AlphaVyne approach | Reference |
|---|---|---|
| Modules write GL items through OBYC and VKOA | Modules never name accounts: they post a business event through `fi.api.PostingApi` (MANDATORY transaction, idempotent by source document), accounts come from determination rules, a failed determination rolls back the whole business document | `docs/ARCHITECTURE.md` section 3.3; `docs/DECISIONS.md` 2026-11-19 Phase 1 decisions 9 and 10 |
| Posted documents can be changed in limited fields (FB02) | Posted journals are immutable and SHA-256 hash-chained per company; corrections are reversals | `docs/DECISIONS.md` 2026-11-19 Phase 1 decision 3 (hash v1/v2) and the DB triggers in fi V1 |
| Manual postings to customer and vendor accounts are possible with special G/L or via FB70 and FB60 | Manual journals on AR/AP reconciliation accounts are refused; sub-ledger lines must come from billing, receipt, invoice or payment processes | `docs/DECISIONS.md` Phase 1 decision 5; A-05 (approved, 'lock them') |
| Year-end can be reopened and special periods accept audit adjustments | Year-end close locks the year for good and reopening is refused | `docs/DECISIONS.md` Phase 1 decision 7; A-05 |
| Number ranges are configured centrally per object | Journal numbers and hash chain are per company and held inside `fi` for atomicity with the chain | `docs/DECISIONS.md` Phase 1 decision 1 |
| Chart of accounts per chart, with account groups | One shared account master plus per-company assignment; 6-character codes whose first digit gives the type | `docs/DECISIONS.md` Phase 1 decision 2 |
| Parallel accounting by ledgers, ledger groups, accounting principles | Two reporting views (Ind AS and US GAAP) from one posting set through an entry scope flag; group IFRS ledger rejected | `docs/backlog.csv` FI-006; A-303 (REJECTED) |
| Tax depreciation area posts to the ledger in a parallel ledger | Book 2 (Income-tax) lives in the sub-ledger only and never posts | A-13 (CHANGED 2026-12-08) |
| Tax engine ships with country content (rates, tax procedure) | Jurisdiction-neutral skeleton, off by default, no rate or statutory rule ships; customer and CA supply every rule; TDS fails closed without a signed code | `docs/DECISIONS.md` 2026-12-02 Wave 7 (tax structure); 2026-12-07 WP-02; A-03, A-04, A-700 |
| Bank statement posting rules create charges and interest postings | Reconciliation never posts; unmatched lines are parked with a reason | `docs/DECISIONS.md` 2026-11-25 FI bank reconciliation; A-409 |
| Payment run produces a payment medium file | No bank file at pilot; payment run books and clears, Finance releases in net banking; foreign-currency vendors skipped | A-14, A-16 |
| Cash discount in payment terms | Rejected for the pilot; payments clear the full residual | A-406 (REJECTED) |
| Intercompany elimination in a group-reporting solution | Eliminations are consolidation adjustments held on the run and never posted to a company ledger | `docs/DECISIONS.md` 2026-11-26 Intercompany (FI-010); A-405 (REJECTED for pilot) |
| Overhead via costing sheets and surcharges | Overhead is carried in the cost-centre activity price; no separate surcharge | `docs/DECISIONS.md` 2026-11-20 order-to-cash/manufacturing block, 'Costing:' line |
| Project and maintenance costs post to FI as well as CO | Project costs, maintenance labour and grade-rate labour are Controlling-only; no payroll, so no ledger entry (to avoid double counting later) | `docs/DECISIONS.md` 2026-11-20 'PS:' line, 2026-11-26 maintenance labour, 2026-12-07 WP-04; A-760 |
| Results analysis posts WIP and revenue | WIP and unbilled revenue are a read-only report with a journal template for the accountant to post | `docs/DECISIONS.md` 2026-12-08 WP-07; A-402, A-763 |
| Contribution margin from CO-PA value fields | Margin = billed revenue minus approved hours at grade cost rate minus direct project cost; per currency, no FX | A-201 (CHANGED), A-762 |
| Configuration through SPRO and transports | Configuration is data with draft, review, activate (four-eyes) and a signed export/import bundle | `docs/ARCHITECTURE.md` section 6 |
| AI features act with broad rights | Tools run as the signed-in user; AI proposes drafts, never posts, pays or approves | `docs/ARCHITECTURE.md` section 7; A-62 |

## 6. Cautions

- Many STRUCTURE-ONLY items (tax engine, TDS, dunning text, report packs) are present as data models and screens, not as working statutory behaviour. They are marked PARTIAL or MISSING in the CSVs on purpose, and no statutory rate or layout ships.
- Evidence level: every behaviour claim rests on code reading; the project's own evidence is stand-in harness tests and a real PostgreSQL 16 for SQL, never Maven or Spring boot (`docs/KNOWN_LIMITATIONS.md`).
- The row for the permanent year-end close conflicts with an approved decision (A-05). It is listed because Indian statutory audits normally post adjustments after 31 March; the decision should be confirmed with the CA before the first year end.
