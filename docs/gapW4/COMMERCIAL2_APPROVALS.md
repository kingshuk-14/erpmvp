# Wave W4 commercial pass 2 (Sales, Materials, CRM, Sourcing): approvals raised (A-2400 to A-2459)

Every row was built behind a switch that defaults to off. With all switches off, documents, prices, stock, the ledger and the reports behave exactly as in wave W3 (identical-result tests in `SdW4Test`, `MmW4Test`, `CrmW4Test`, `SrcW4Test`). No statutory constant, tax rate, account or posting template is in the code: ledger effects go through `fi.api.PostingApi` / `EventPosting` and the existing Finance determination. `docs/APPROVALS_REQUIRED.md` is not edited; the integrator merges these rows.

| ID | Topic | Decision needed | Built behind | Default |
|---|---|---|---|---|
| A-2400 | Customer sales defaults (SD-002; extends A-1979) | Which defaults a customer-sales-area record carries into a new order: shipping condition, partial-delivery rule (ANY or COMPLETE), order combination, over- and under-delivery tolerance in basis points, delivery priority. Built: the order header takes them when the order does not name its own. Which customers get which values is master data. | sd.w4.customer_defaults | Off |
| A-2401 | Item categories (SD-018; extends A-1757) | Behaviours STANDARD, FREE_OF_CHARGE (the line value is zeroed, the value given away is kept as freeValue) and NON_STOCK (no availability check, no stock movement on delivery or return). Which category each material or line uses is reference data (ref ITEM_CATEGORY). A delivery that holds only free lines has nothing to bill (Finance refuses a zero amount). Text-only categories are not built (line texts exist). Revenue posting is unchanged (same Finance event, no new account). | sd.w4.item_categories | Off |
| A-2402 | Delivery rules per customer and material (SD-048; builds on A-1979) | Tolerance order of precedence (material, then customer, then company), whether COMPLETE means the whole order must be deliverable before any delivery, and the grouping of the delivery proposal (priority, customer, ship-to plant and storage location, shipping condition, incoterm, order unless the customer combines orders). The proposal creates nothing. A split by weight or volume is not built. | sd.w4.delivery_rules, sd.w4.delivery_proposal | Off |
| A-2403 | Shipping paperwork (SD-052) | Layout of the packing list and the shipping label PDF (one page per handling unit; a delivery without packing documents is treated as one unit of all its lines). No carrier label format, barcode standard or carrier interface is built. | sd.w4.shipping_paperwork | Off |
| A-2404 | Billing dimensions (SD-060, SD-031 in part; points to A-1316) | Built: the invoice and credit memo pass the order's profit centre, segment, project and qualified WBS element to Finance as ledger dimensions, and split the net revenue by the material's revenue group when the lines add up to the net amount. A WBS element needs a project. The account for each dimension value stays Finance's determination; no account is named here. Profit-centre determination rules and time-and-material billing from timesheets are NOT built. | sd.w4.billing_dimensions | Off |
| A-2405 | Profitability analysis (SD-079) | Which characteristics the owner wants beyond CUSTOMER, MATERIAL, SALES_AREA, CHANNEL, DIVISION, SALES_ORG, MONTH, CURRENCY, and which cost basis counts (built: the cost recorded on the delivery lines). A read-only report; nothing is posted and no CO-PA ledger exists. | sd.w4.profitability | Off |
| A-2410 | Material extension data (MM-001 follow-up) | Built: reference data MATERIAL_EXT (GTIN with GS1 check digit, HSN code digits only, gross and net weight). The HSN code list and rates are not checked; the company sets them (A-1966). | mm.w4.material_ext | Off |
| A-2411 | Service master (MM-050) | Built: reference data SERVICE_MASTER (service, unit, short text, price limit); a service entry sheet line that names a service is checked against it (unit, price limit). The tax code of a service stays with Finance determination. | mm.w4.service_master | Off |
| A-2412 | Evaluated receipt settlement drafts (MM-081; A-1506 stays open) | Built: for suppliers listed in ERS_VENDOR, a proposal of their goods receipts with no invoice, and a DRAFT supplier invoice (invoice number ERS-<receipt>, one per receipt; a unique index blocks a second one). A person reviews and posts it through the normal invoice path. Not built: self-billing legal text, GST on self-billing, the supplier's acceptance, automatic posting. Those wait for A-1506. | mm.w4.ers_enabled | Off |
| A-2413 | Revaluation proposal (MM-069; extends A-2231) | Built: compares stock value with the basis in REVAL_BASIS and lists differences above mm.w4.reval_threshold_bp; with create=true it makes a DRAFT revaluation document (needs mm.revaluation.enabled). Posting stays with A-2231. | mm.w4.reval_proposal | Off |
| A-2414 | Movement simulation (MM-070) | Built: shows the ledger lines a movement would make and what would stop it (through EventPosting.problems); nothing is posted or stored. | mm.w4.movement_simulation | Off |
| A-2420 | Satisfaction survey sending (CRM-040) | Built: for a resolved or closed ticket, one e-mail with the survey link, to the typed address or the customer's address in master data; once per ticket; not when a satisfaction record already exists; idempotency key crm-survey-<ticket>; the send is audited. Wording (subject, body, base URL) is configuration. Needs the mail provider (A-1974 family); without one the send is recorded as failed and can be repeated. Consent and opt-out rules for marketing do not apply to a service survey; confirm that reading. | crm.w4.survey_send | Off |
| A-2430 | Supplier change request from the portal (SRC-023; extends A-2238) | Built: a signed-in supplier raises a PROFILE, CONTACT, BANK or TAX request for its own vendor only (submitted at once; the requester is the portal login, so the buyer-side four-eyes rule of A-2238 holds). Nothing in master data changes until a buyer approves. Role seeding: src.portal.supplier_change. | src.w3.supplier_changes | Off |
| A-2431 | Files on a bid from the portal (SRC-019; builds on A-1972) | Built: the supplier attaches files to its own DRAFT bid only (type and size limits from the W2 file configuration; name stripped of any path). Needs a SrcFiles storage adapter (A-1972); without one the call is refused. Virus scanning is not built. | src.w3.bid_files plus the W2 files configuration | Off |
| A-2432 | Portal invoice with lines and bid revision forms (SRC; UI only) | No new backend rule: the portal forms use the existing endpoints (src.portalinv.lines_enabled, bid revisionOf / alternativeOf from A-2235). The staff invitation by e-mail page uses src.rfq.invite_email (W2). | existing switches | Off |

## Rows that depend on an open approval: classification

Built only where the approval is not truly blocking (default off, fail closed, no statutory constants). The others are listed with the approval they wait for; none of them is built here.

| Row | Classification | Why |
|---|---|---|
| SD-002, SD-018, SD-048, SD-052, SD-079 | BUILT (A-2400 to A-2405) | No open approval blocks them; all behind default-off switches. |
| SD-060, SD-031 | PARTLY built (A-2404) | Dimension pass-through is neutral; profit-centre determination rules, account assignment and time-and-material billing wait for A-1316, A-32, A-763. |
| SD-068 | NOT BUILT | Foreign-currency revenue posting and revaluation need Finance's rate and difference accounts (A-02, A-05, A-780 to A-783). |
| SD-078 | NOT BUILT | Needs the owner's restriction lists and a screening service (A-141). |
| SD-009 | NOT BUILT | Customer portal: statutory content and external exposure (A-1384, A-1385, A-17, A-18). |
| SD-056 | Already built (B2/W1) | Pro forma PDF, debit and cancel types exist; statutory layout stays under A-1420 to A-1436. |
| SD-028 | Already built (W2) | Rebates built; the accrual posting waits for A-1958; free goods come through SD-018. |
| SD-045 | Already built (W2) | Credit cases built; scoring and external credit data wait for A-1956. |
| SD-067 | Already built (W2) | Export realisation tracking built; the statutory treatment waits for A-1959. |
| MM-005 | Already built (W2) | Plant-data mass change; basic-data mass change belongs to platform master data (A-1974). |
| MM-024 | NOT BUILT | Consignment, third-party and limit items need Finance events and liability accounts (A-1504, A-1508). |
| MM-025 | NOT BUILT | Account assignment categories on goods lines change account determination (A-1315). |
| MM-039 | NOT BUILT | Foreign-currency purchase orders need rate and difference accounts (A-1358). |
| MM-077 | NOT BUILT | Memo against a purchase-order invoice changes the three-way match posting (A-1351). |
| MM-083 | NOT BUILT | Withholding tax: statutory rates and sections (A-720 to A-726). |
| MM-090 | NOT BUILT | Punch-out needs external supplier credentials (A-120). |
| MM-002 (stock and account behaviour per material type) | NOT BUILT | Follows valuation class determination (A-1766). |
| MM-004 (base-quantity receipts) | NOT BUILT | StockApi has no alternative-unit support; PO-line conversion exists (W2). |
| SD-002 (CUSTOMER_SALES master) | Existed (W1) | W4 adds the delivery default fields only. |
