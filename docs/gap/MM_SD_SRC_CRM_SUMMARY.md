# MM, SD, SRC, CRM gap analysis against SAP S/4HANA (and Ariba / Sales and Service Cloud)

Repo read: `/home/claude/work/alphavyne-erp` at main bd4eee8 (read-only). Output: `MM_GAPS.csv`, `SD_GAPS.csv`, `SRC_GAPS.csv`, `CRM_GAPS.csv` in this folder; each row is one SAP capability with evidence from code, config keys, endpoints or docs. Row numbers below are line numbers in the CSV (header is line 1).

## How to read the status

- **PRESENT** means code exists with the cited evidence and the backlog records stand-in test evidence. It does not mean verified under Maven/Spring: `docs/KNOWN_LIMITATIONS.md` says the Spring Boot application has never been started and `mvn verify` has never run (A-11). Treat every PRESENT as 'built, unproven on the real stack'.
- **PARTIAL** means the core is built but a concrete piece named in the row is missing or flag-gated off by default. **MISSING** means no code found (grep and file reads; evidence column says what was searched).
- Customer impact is for the first customer (Indian IT-services company: projects, sales, procurement, HR without payroll; `docs/PILOT_RUNBOOK.md` puts payroll, GST e-invoicing and manufacturing out of scope). A `| trading/mfg:` suffix gives the impact for manufacturing or trading customers.
- SAP capability lists come from consultant-level knowledge of the IMG and apps. Two SAP Learning pages were located by search and are cited in rows: https://learning.sap.com/courses/configuring-pricing-in-sap-s-4hana-sales/introducing-the-condition-technique and https://learning.sap.com/courses/invoice-verification-in-sap-s-4hana/entering-invoices-with-variances-1. The page bodies were not fetched; nothing else was verified online.

## Counts per module and status

| Module | Rows | PRESENT | PARTIAL | MISSING | HIGH-impact rows not PRESENT |
|---|---:|---:|---:|---:|---:|
| MM | 103 | 26 | 50 | 27 | 13 |
| SD | 85 | 19 | 31 | 35 | 17 |
| SRC | 59 | 25 | 18 | 16 | 2 |
| CRM | 52 | 14 | 13 | 25 | 10 |
| **Total** | 299 | 84 | 112 | 103 | 42 |

## Counts per area

### MM

| Area | PRESENT | PARTIAL | MISSING |
|---|---:|---:|---:|
| Master data | 3 | 11 | 5 |
| Organisation | 1 | 4 | 1 |
| Purchase requisition | 1 | 3 | 0 |
| Purchase order | 1 | 7 | 5 |
| Goods receipt | 3 | 5 | 1 |
| Inventory | 7 | 5 | 1 |
| Valuation | 1 | 2 | 4 |
| Invoice verification | 3 | 6 | 7 |
| Sourcing | 3 | 1 | 0 |
| Subcontracting | 1 | 0 | 0 |
| Foreign trade | 0 | 1 | 0 |
| Authorisation | 0 | 1 | 0 |
| Integration | 1 | 1 | 1 |
| Reporting | 0 | 1 | 0 |
| Data migration | 0 | 0 | 1 |
| Batch jobs | 0 | 1 | 0 |
| Statutory | 0 | 1 | 1 |
| AI / Extras | 1 | 0 | 0 |

### SD

| Area | PRESENT | PARTIAL | MISSING |
|---|---:|---:|---:|
| Master data | 1 | 3 | 5 |
| Organisation | 0 | 0 | 3 |
| Sales documents | 5 | 4 | 10 |
| Pricing | 1 | 5 | 3 |
| Availability | 0 | 1 | 1 |
| Credit | 1 | 0 | 2 |
| Delivery | 2 | 1 | 4 |
| Billing | 2 | 4 | 4 |
| Tax / statutory | 0 | 7 | 0 |
| Returns | 1 | 0 | 0 |
| Output | 2 | 1 | 1 |
| Integration | 3 | 2 | 1 |
| Reporting | 0 | 1 | 0 |
| Authorisation | 0 | 1 | 0 |
| Batch jobs | 0 | 1 | 0 |
| Data migration | 0 | 0 | 1 |
| AI / Extras | 1 | 0 | 0 |

### SRC

| Area | PRESENT | PARTIAL | MISSING |
|---|---:|---:|---:|
| Sourcing events | 2 | 5 | 1 |
| Bid evaluation | 2 | 1 | 3 |
| Auctions | 1 | 0 | 1 |
| Supplier lifecycle | 3 | 4 | 2 |
| Supplier performance | 1 | 0 | 0 |
| Supplier risk | 2 | 0 | 1 |
| Contracts | 6 | 2 | 2 |
| Spend & category | 2 | 1 | 1 |
| Collaboration | 1 | 4 | 2 |
| Controls | 2 | 0 | 2 |
| Integration | 3 | 0 | 0 |
| Data migration | 0 | 0 | 1 |
| Guided buying | 0 | 1 | 0 |

### CRM

| Area | PRESENT | PARTIAL | MISSING |
|---|---:|---:|---:|
| Accounts & contacts | 2 | 2 | 5 |
| Leads | 2 | 1 | 2 |
| Opportunities | 2 | 3 | 2 |
| Forecasting | 1 | 1 | 1 |
| Activities | 1 | 0 | 2 |
| Campaigns | 2 | 0 | 1 |
| Service tickets | 1 | 3 | 7 |
| Self-service | 1 | 0 | 0 |
| Analytics | 1 | 2 | 1 |
| Platform | 1 | 1 | 4 |

Gaps that need an approval before building (statutory, external service, hard-to-reverse accounting, new dependency or personal data): 77 of 215 open rows. These must be added to `docs/APPROVALS_REQUIRED.md` (next free ids) when picked up.

## Top 25 gaps for the pilot customer (Indian IT-services company)

Ranked by what blocks or weakens day-to-day purchasing, selling and invoicing for a services firm, assuming finance issues statutory GST invoices outside AlphaVyne during the pilot (QUICK_START). Items marked * need an approval first.

| # | Module | CSV row | Gap | Why it matters now |
|---:|---|---:|---|---|
| 1 | MM | 77 | Invoice without PO reference (G/L/vendor invoice, FB60/FB65, parked invoice) for expenses | Non-PO vendor invoices (rent, utilities, travel, licences) cannot be booked to AP at all; FI blocks manual AP journals (DECISIONS Phase 1 #5). Without this, every expense needs a dummy PO.* |
| 2 | SD | 32 | Project-based selling: sales order account assignment to WBS, billing plan from PS, resour | No time-and-material billing from approved timesheets; only milestone/advance/retention via PS. QUICK_START promises T&M but BillingPlanService supports milestones only. Core revenue path for a services firm.* |
| 3 | SD | 19 | Item categories (standard, text, free-of-charge, service/non-stock, third-party, BOM heade | Every sales line must be a stocked material (delivery posts stock issue). Services and licences cannot use order-delivery-billing.* |
| 4 | SD | 55 | Order-related billing without delivery (service items, billing plans on order, text items) | Billing requires a posted delivery; the only service billing paths are PS plans and subscriptions.* |
| 5 | SD | 17 | Change sales order after confirmation (quantity, price, date, add/delete lines, reject ite | Confirmed orders cannot be amended, only cancelled and re-keyed; no change log. |
| 6 | MM | 32 | Change purchase order after release (version, change documents, re-release on value change | Released POs cannot be amended (price, quantity, date); cancel and recreate only. |
| 7 | SD | 58 | Debit memo request / credit memo request without return (price correction, goodwill, invoi | Invoice errors can only be fixed by cancel-and-rebill; credits need a return document.* |
| 8 | MM | 15 | Payment terms master (ZTERM): net days, cash-discount days/percent, baseline date, instalm | Payment terms are free text; payment run uses one global term (fi.ap.payment_terms_days); no discount terms.* |
| 9 | SD | 3 | Customer sales-area data: payment terms, incoterms, shipping condition, pricing group/pric | No customer payment terms, tax class or defaults; each order re-types terms; ageing and dunning cannot use them.* |
| 10 | SD | 13 | Sales document number ranges per document type, sales org and fiscal year; GST-compliant i | Invoice numbers are one global range with no fiscal-year series; blocks moving statutory invoicing into AlphaVyne.* |
| 11 | SD | 65 | GST invoice content: CGST/SGST/IGST split, HSN/SAC, place of supply, reverse-charge flag,  | Invoice PDF exists but behind a default-off flag, with tax typed not calculated; the pilot issues statutory invoices elsewhere.* |
| 12 | SD | 64 | Output tax determination (tax classification x material x place of supply) and tax conditi | Tax engine ships without rates and does not derive tax from customer, material or place of supply.* |
| 13 | MM | 14 | Vendor bank details with IFSC/IBAN, bank-detail change control and verification | No bank account data on vendors, so no payment advice/file and no bank-change control.* |
| 14 | SRC | 24 | Supplier-initiated profile and bank-detail change requests with approval and audit | No controlled bank/tax change workflow; fraud-control gap that pairs with the vendor bank row.* |
| 15 | MM | 97 | Attachments / document management on PR, PO, IV (quotes, contracts, delivery notes, scanne | No file attachments on PR/PO/IV/contracts; audit evidence stays outside the system.* |
| 16 | SD | 72 | Output determination (condition technique) for quotation, order confirmation, delivery not | No quotation, order confirmation, credit memo or e-mailed invoice output; PO and invoice PDFs are flag-gated and only the PO can be mailed. |
| 17 | MM | 35 | PO output: print form (PDF), e-mail transmission, EDI, output determination by vendor/PO t | PO PDF and mail send are default-off; mail channel not enabled (A-801). |
| 18 | SD | 61 | Revenue account determination (VKOA by account assignment group, material account group, c | Billing posts GROSS/NET with no product dimension, so services, licences and AMC share one revenue account.* |
| 19 | MM | 26 | Account assignment categories (K cost centre, P project, A asset, F order, U unknown) on P | Goods for expense or asset (laptops, stationery) cannot be account-assigned on the PO; workaround is receive-to-stock then issue.* |
| 20 | MM | 51 | Service entry sheet / service acquisition (service master, specification lines, acceptance | Service procurement (sub-contractor consultants) works only behind mm.service_accrual_enabled, with no service master or entry-sheet approval.* |
| 21 | SD | 31 | Sales document approval / release by value, discount depth or margin before sending or con | Only credit release is chain-gated; deal size, discount and margin are not. |
| 22 | MM | 78 | Vendor credit memo and invoice reversal; subsequent debit/credit | No vendor credit memo or subsequent debit/credit; only reversal.* |
| 23 | MM | 84 | Withholding tax (TDS) on vendor payments | Built and tested on stand-in evidence but flag off and awaiting A-720 to A-726 and CA sign-off.* |
| 24 | CRM | 4 | Account owner / sales rep assignment and account teams | Owner is whoever created the record; no assignment, so pipeline and quota reporting by rep is unreliable. |
| 25 | CRM | 35 | Ticket assignment: agent, team/queue, auto-routing, workload, escalation hierarchy | Tickets have no agent or queue; SLA is on calendar hours without pause states (see SLA row). |

Next in line for the pilot but outside the top 25: CRM prospect lifecycle and lead conversion that creates the account (CRM row 3), CRM renewal management (row 45), CRM SLA business hours/pause (row 33), foreign-currency POs and invoices (MM row 40, SD row 69), TDS receivable (SD row 70), data-migration importers for prices, credit limits, open POs and CRM data (MM row 100, SD row 84, CRM row 50).

## Top 25 gaps for a general customer (trading, manufacturing, multi-site)

| # | Module | CSV row | Gap | Why it matters |
|---:|---|---:|---|---|
| 1 | SD | 11 | Sales area: sales organisation, distribution channel, division, sales office/group | No sales organisation, channel, division; authorisation, pricing and numbering cannot key on them. |
| 2 | MM | 22 | Purchasing organisation and purchasing group (assignment to plant/company; org-level autho | No purchasing org or group for authorisation, approval criteria and reporting. |
| 3 | SD | 33 | Condition technique: condition tables, access sequences, condition types, pricing procedur | Fixed access order and calculation; no access sequences, pricing procedure, price lists or customer/material pricing groups. |
| 4 | SD | 36 | Price lists, customer price groups, material pricing groups, customer groups | No price lists or pricing groups; no header conditions or exclusion logic (see manual conditions row). |
| 5 | SD | 6 | Partner functions on sales documents: sold-to, ship-to, bill-to, payer, sales employee, fo | No ship-to/bill-to/payer/sales employee on documents. |
| 6 | SD | 19 | Item categories (standard, text, free-of-charge, service/non-stock, third-party, BOM heade | No standard/free-of-charge/third-party/BOM item categories or schedule lines. |
| 7 | SD | 20 | Schedule lines and schedule line categories (multiple delivery dates/quantities, confirmed | One requested date per order; no multi-date schedule lines or confirmed quantities. |
| 8 | SD | 56 | Billing due list and collective billing (VF04/VF06), background billing run, split criteri | No billing due list or collective billing. |
| 9 | SD | 48 | Reverse/cancel a posted goods issue (VL09) and change posted delivery | Posted deliveries cannot be reversed; recovery needs billing and a return. |
| 10 | SD | 50 | Packing / handling units, packaging materials, loading and transportation | No packing, HUs, loading, shipping point or route; no delivery note output. |
| 11 | SD | 42 | Availability check (ATP) with checking group/rule, scope (stock, receipts, reservations),  | No checking rules or groups, product allocation or backorder processing. |
| 12 | SD | 45 | Credit control areas, credit segments, risk categories, credit groups, check rules (oldest | Single exposure number per customer; no overdue/dunning/document-value credit checks. |
| 13 | MM | 47 | Return delivery to vendor (122/161) with vendor credit/debit note and PO history | No return-to-vendor movement. |
| 14 | MM | 18 | Source list (ME01) and quota arrangement (MEQ1) | No source list, quota arrangement or automatic source assignment; info record is price-only. |
| 15 | MM | 10 | Purchasing view of material: purchasing group, order unit, GR processing time, tolerance ( | No planning parameters (MRP type, safety stock, lot size) and no net-requirements MRP feeding PRs. |
| 16 | MM | 67 | Price change / revaluation of stock (standard price change, MR21, MR22 material debit/cred | Cannot change standard price or price control once stock exists; no period-end valuation or provisioning. |
| 17 | MM | 70 | Material Ledger / actual costing / multiple currencies valuation | No actual costing or price-difference distribution. |
| 18 | MM | 57 | Physical inventory: count document, freeze book inventory, recount, difference list, toler | No count document, freeze, recount or tolerance approval. |
| 19 | MM | 61 | Special stock: consignment, pipeline, project stock, sales-order stock, subcontracting sto | No consignment, project or sales-order stock. |
| 20 | MM | 45 | Delivery tolerances: over-delivery, under-delivery, unlimited over-delivery, delivery-comp | Only a single over-delivery tolerance; no under-delivery, unlimited or delivery-completed. |
| 21 | MM | 2 | Material master - basic data (description, type, base UoM, material group, division, weigh | Four fields: no material group, weights, GTIN, UoM conversion table. |
| 22 | SD | 66 | E-invoice IRN/QR generation via GSP/IRP and print on invoice (SD-005) | E-invoice, e-way bill and GSTR reconciliation are structure only (A-17, A-702). |
| 23 | SRC | 12 | Award scenarios: split award by line/lot/quantity, constraints, what-if | Single-winner awards only; no split award, TCO or sealed/two-envelope bids. |
| 24 | CRM | 48 | Record-level security: own / team / all visibility for leads, opportunities, tickets | Any CRM reader sees all records; no territories or teams; no admin-configurable custom fields. |
| 25 | CRM | 38 | Multi-channel intake: e-mail-to-ticket, web form, chat, phone/CTI, WhatsApp | Tickets only from internal entry or the portal; no e-mail-to-ticket, knowledge base or entitlements. |

Also material for general customers: rebates and free goods (SD), intercompany billing, scheduling agreements and consignment (SD), variant configuration, revenue recognition (SD), EDI/B2B connectivity (SRC), forward auctions (SRC), field service and e-mail marketing (CRM). All are rows in the CSVs.

## Deliberate differences from SAP (not defects)

| Difference | Why | Reference |
|---|---|---|
| One Business Partner for customer, vendor, employee, bank; CRM and SRC add views instead of copies | Avoids KNA1/LFA1 duplication and sync (SAP CVI) | docs/ARCHITECTURE.md section 3.1; docs/DECISIONS.md Phase 1 |
| Organisation is company code, plant, storage location, cost and profit centre only; no purchasing org or sales area | Coarse org scoping with fine-grained actions | docs/DECISIONS.md 2026-11-19 'Coarse org.unit.* permissions'; A-08 |
| Documents are generic records (one table per module, jsonb data) with code-defined document types and transitions instead of per-object tables and IMG customising | One engine gives audit, numbering, workflow and AI tools; no per-module migrations (mm/sd/src/crm have V1/V2 only) | docs/DECISIONS.md 2026-11-19 generic record engine; WP-06 and WP-09 'no migration needed' |
| Account determination is a rule table per business event with specificity ranking (company, tax code, partner group, material group, plant); a missing rule rolls back the business transaction | Replaces OBYC/VKOA transaction keys; fail-closed like SAP | docs/DECISIONS.md Phase 1 #10; docs/ARCHITECTURE.md section 3.3 |
| Posted documents are immutable; correction by reversal or counter-movement only; no edit of released/confirmed documents | Ledger integrity (hash chain); consequence is the PO/SO change gap | docs/DECISIONS.md P2P 2026-11-19; docs/ADMIN_GUIDE.md section 4 |
| GR/IR is booked at order price; invoice difference goes to price variance; three-way match quantity is received-minus-invoiced with a price tolerance equal to the larger of value and percent | Simplified OMR6 tolerance model | docs/DECISIONS.md P2P 2026-11-19 |
| Quality-inspection and blocked stock are two configured storage-location codes, not stock types | Avoids a new stock dimension | docs/DECISIONS.md 2026-11-25 MM-009 |
| Valuation is FIFO, moving average or standard price only (no LIFO, split valuation or Material Ledger); price control and standard price cannot change while stock exists | Revaluation needs accounting sign-off | docs/DECISIONS.md 2026-11-25 MM depth; A-02 |
| Contracts and RFQs live in SRC; MM consumes them through SPIs (ContractPricing, SupplierStanding); vendor evaluation is the SRC scorecard | Keeps modules acyclic; one sourcing truth | docs/DECISIONS.md Wave 2 materials MM-003; wave 4 close people/sourcing |
| Pricing is data (conditions) with fixed precedence and calculation order; a typed price replaces all conditions | Simple, explainable engine; configurable procedures deferred | docs/DECISIONS.md 2026-11-25 SD pricing; PricingService javadoc |
| ATP is dated, includes open supply, and capable-to-promise through an SPI; no checking groups | Planning simplification | docs/DECISIONS.md 2026-11-25 SD ATP |
| Credit exposure = receivables plus open orders in company currency; foreign-currency orders only with sd.fx.enabled | Avoid mixing currencies in limits | docs/DECISIONS.md WP-06; A-141 |
| Tax is typed unless the empty-by-default tax engine is on; no statutory rates, IRN, QR or e-way bill logic shipped | Statutory content needs named reviewers | docs/DECISIONS.md wave 7; A-03, A-15, A-17, A-700 to A-702 |
| Service PO lines are expensed to a cost object at receipt (book-at-receipt), behind a flag; service receipts are not reversed | Project cost accuracy | docs/DECISIONS.md WP-05; A-400, A-764, A-765 |
| Nothing is marked sent unless a transport confirms hand-over; PO PDF and mail are off by default | Never lie about transmission | docs/DECISIONS.md WP-08, WP-09 |
| Customer and supplier portals are opt-in, allow-listed, MFA-protected and field-projected; hidden in the pilot | External exposure needs infrastructure sign-off | docs/DECISIONS.md WP-13; A-18, A-26, A-140, A-741 |
| CRM owner = creator, forecast by owner and month, SLA on calendar hours, campaign attribution | Simplified first cut | docs/DECISIONS.md 2026-11-20 and 2026-11-25 CRM entries |
| Row-level security exists only in HCM; other modules scope by company code and plant | Scoped rollout | docs/DECISIONS.md 2026-11-25 HCM scope |
| Landed cost is allocated but not capitalised into stock; no customs rules | Needs accountant decision | docs/DECISIONS.md wave 2 materials MM-011; A-122 |
| AI features propose and humans dispose; copilot tools run as the user and providers are default-deny | Governance | docs/ARCHITECTURE.md section 7; A-62 |

## Notes and caveats

- This analysis compares against SAP S/4HANA capabilities a functional consultant would test. AlphaVyne states in docs/COMPLETION_PLAN.md that it targets requirement parity, not SAP feature parity, so a long MISSING list in configuration breadth (pricing procedures, copy control, item categories, special stock) is by design; the HIGH rows are those that hurt a services firm now.
- Evidence is stand-in harness only (JDK mini-runner, in-memory services, PostgreSQL 16 for SQL, Chromium against a dev harness). No row is verified under Maven, Spring boot or Flyway-on-boot.
- Several backlog statuses are optimistic relative to depth: MM-001, SD-001/003/004/007, CRM-001 are DONE in the backlog but the rows above list real configuration gaps (change after confirmation, item categories, ticket assignment).
- The QUICK_START statement that billing plans support 'fixed milestones or time-and-material' is not supported by `ps/internal/service/BillingPlanService.java` (milestone, advance and retention only). Fix the document or build the feature.
